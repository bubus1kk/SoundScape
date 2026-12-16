-- Reuse positive Audius verdicts for selection only. No source timestamps or playback URLs are modified.
-- Replace existing functions in place to retain the service-only grants.
CREATE OR REPLACE FUNCTION public.edge_search_catalog(
  p_query text, p_genres integer[], p_moods integer[], p_only_in_app boolean,
  p_live_ids uuid[], p_offset integer, p_limit integer
)
RETURNS TABLE(id uuid, title text, artist text, "durationMs" integer, availability text, provider text)
LANGUAGE sql STABLE SECURITY INVOKER SET search_path = '' AS $$
  SELECT t.id, t.title, coalesce(credits.artist, 'Unknown artist'), t.duration_ms,
    CASE WHEN source.can_stream THEN 'IN_APP' ELSE 'EXTERNAL_ONLY' END, source.provider::text
  FROM public.tracks t
  LEFT JOIN LATERAL (
    SELECT string_agg(a.name, ', ' ORDER BY ta.credit_order) AS artist
    FROM public.track_artists ta JOIN public.artists a ON a.id = ta.artist_id
    WHERE ta.track_id = t.id
  ) credits ON true
  JOIN LATERAL (
    SELECT s.provider, (s.provider = 'AUDIUS' AND s.can_stream AND s.verified_at <= statement_timestamp()) AS can_stream
    FROM public.track_sources s
    WHERE s.track_id = t.id AND s.verified_at IS NOT NULL AND (
      (s.provider = 'AUDIUS' AND s.can_stream AND s.verified_at <= statement_timestamp()) OR (NOT p_only_in_app AND (s.provider <> 'AUDIUS' OR NOT s.can_stream) AND (
        (s.provider = 'AUDIUS' AND s.external_url ~ '^https://(www\.)?audius\.co/[A-Za-z0-9_\-/%?=.&]+$')
        OR (s.provider = 'APPLE_MUSIC' AND s.external_url ~ '^https://music\.apple\.com/[^[:space:]]+$')
        OR (s.provider = 'BANDCAMP' AND s.external_url ~ '^https://[a-z0-9-]+\.bandcamp\.com/[^[:space:]]+$')
      ))
    )
    ORDER BY can_stream DESC, s.provider, s.provider_track_id
    LIMIT 1
  ) source ON true
  WHERE (t.id = ANY(p_live_ids) OR strpos(lower(t.title), lower(p_query)) > 0
    OR strpos(lower(credits.artist), lower(p_query)) > 0)
    AND (t.id = ANY(p_live_ids) OR cardinality(p_genres) = 0 OR EXISTS (
      SELECT 1 FROM public.track_genres g WHERE g.track_id = t.id AND g.genre_id = ANY(p_genres)
    ))
    AND (t.id = ANY(p_live_ids) OR cardinality(p_moods) = 0 OR EXISTS (
      SELECT 1 FROM public.track_moods m WHERE m.track_id = t.id AND m.mood_id = ANY(p_moods)
    ))
  ORDER BY lower(t.title), t.id
  LIMIT least(greatest(p_limit, 1), 1051)
  OFFSET greatest(p_offset, 0);
$$;

CREATE OR REPLACE FUNCTION public.edge_catalog_search_page(
  p_hash text, p_offset integer, p_limit integer, p_items jsonb DEFAULT NULL
)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY INVOKER SET search_path = '' AS $$
DECLARE
  snapshot jsonb;
  expiry timestamptz;
BEGIN
  IF p_hash IS NULL OR p_hash !~ '^[a-f0-9]{64}$'
    OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 1000
    OR p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 1051 THEN
    RAISE EXCEPTION 'INVALID_CATALOG_PAGE' USING ERRCODE = '22023';
  END IF;

  SELECT s.items INTO snapshot FROM internal.catalog_search_snapshots s
  WHERE s.query_hash = p_hash AND s.expires_at > now();

  IF snapshot IS NULL AND p_items IS NOT NULL THEN
    IF jsonb_typeof(p_items) <> 'array' OR jsonb_array_length(p_items) > 1051 THEN
      RAISE EXCEPTION 'INVALID_CATALOG_SNAPSHOT' USING ERRCODE = '22023';
    END IF;
    DELETE FROM internal.catalog_search_snapshots s
    WHERE s.query_hash IN (
      SELECT expired.query_hash FROM internal.catalog_search_snapshots expired
      WHERE expired.expires_at <= now() AND expired.query_hash <> p_hash
      ORDER BY expired.expires_at LIMIT 50 FOR UPDATE SKIP LOCKED
    );
    expiry := now() + interval '3 minutes';
    INSERT INTO internal.catalog_search_snapshots(query_hash, items, expires_at)
    VALUES (p_hash, p_items, expiry)
    ON CONFLICT (query_hash) DO UPDATE SET items = EXCLUDED.items, expires_at = EXCLUDED.expires_at
      WHERE internal.catalog_search_snapshots.expires_at <= now()
    RETURNING items INTO snapshot;
    IF snapshot IS NULL THEN
      SELECT s.items INTO snapshot FROM internal.catalog_search_snapshots s WHERE s.query_hash = p_hash;
    END IF;
  END IF;

  IF snapshot IS NULL THEN RETURN NULL; END IF;
  RETURN coalesce((
    SELECT jsonb_agg(entry.value ORDER BY entry.position)
    FROM jsonb_array_elements(snapshot) WITH ORDINALITY AS entry(value, position)
    WHERE entry.position > p_offset AND entry.position <= p_offset + p_limit
    AND (
      entry.value->>'availability' IS DISTINCT FROM 'IN_APP' OR EXISTS (
        SELECT 1 FROM public.track_sources s
        WHERE s.track_id = (entry.value->>'id')::uuid AND s.provider = 'AUDIUS' AND s.can_stream
          AND s.verified_at <= statement_timestamp()
      )
    )
  ), '[]'::jsonb);
END;
$$;

CREATE OR REPLACE FUNCTION public.edge_fresh_audius_track_ids(p_ids uuid[])
RETURNS TABLE(track_id uuid)
LANGUAGE sql STABLE SECURITY INVOKER SET search_path = '' AS $$
  SELECT DISTINCT s.track_id FROM public.track_sources s
  WHERE cardinality(p_ids)<=10000 AND s.track_id=ANY(p_ids)
    AND s.provider='AUDIUS' AND s.can_stream
    AND s.verified_at<=statement_timestamp();
$$;

CREATE OR REPLACE FUNCTION public.edge_catalog_search_slots(
  p_hash text, p_offset integer, p_limit integer, p_refresh_from integer,
  p_probe_limit integer, p_items jsonb
)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY INVOKER SET search_path = '' AS $$
DECLARE
  snapshot jsonb;
  expiry timestamptz;
BEGIN
  IF p_hash IS NULL OR p_hash !~ '^[a-f0-9]{64}$'
    OR p_offset IS NULL OR p_offset NOT BETWEEN 0 AND 1000
    OR p_limit IS NULL OR p_limit NOT BETWEEN 1 AND 1051
    OR p_refresh_from IS NULL OR p_refresh_from NOT BETWEEN p_offset AND p_offset + p_limit - 1
    OR p_probe_limit IS NULL OR p_probe_limit NOT BETWEEN 0 AND 6 THEN
    RAISE EXCEPTION 'INVALID_CATALOG_PAGE' USING ERRCODE = '22023';
  END IF;

  SELECT s.items,s.expires_at INTO snapshot,expiry FROM internal.catalog_search_snapshots s
  WHERE s.query_hash = p_hash AND s.expires_at > now();

  IF snapshot IS NULL AND p_items IS NOT NULL THEN
    IF jsonb_typeof(p_items) <> 'array' OR jsonb_array_length(p_items) > 1051 THEN
      RAISE EXCEPTION 'INVALID_CATALOG_SNAPSHOT' USING ERRCODE = '22023';
    END IF;
    DELETE FROM internal.catalog_search_snapshots s
    WHERE s.query_hash IN (
      SELECT expired.query_hash FROM internal.catalog_search_snapshots expired
      WHERE expired.expires_at <= now() AND expired.query_hash <> p_hash
      ORDER BY expired.expires_at LIMIT 50 FOR UPDATE SKIP LOCKED
    );
    INSERT INTO internal.catalog_search_snapshots(query_hash,items,expires_at)
    VALUES (p_hash,p_items,now()+interval '3 minutes')
    ON CONFLICT (query_hash) DO UPDATE SET items=excluded.items,expires_at=excluded.expires_at
      WHERE internal.catalog_search_snapshots.expires_at<=now()
    RETURNING items,expires_at INTO snapshot,expiry;
    IF snapshot IS NULL THEN
      SELECT s.items,s.expires_at INTO snapshot,expiry FROM internal.catalog_search_snapshots s
      WHERE s.query_hash=p_hash;
    END IF;
  END IF;

  IF snapshot IS NULL THEN RETURN NULL; END IF;
  RETURN (
    -- Re-read the verdict even in a cached page. A revoked source leaves a hole.
    SELECT jsonb_build_object(
      'expiresAt',expiry,
      'slots',coalesce(jsonb_agg(CASE WHEN EXISTS (
        SELECT FROM public.track_sources s
        WHERE s.track_id=(entry.value->>'id')::uuid AND s.verified_at<=statement_timestamp()
          AND CASE WHEN entry.value->>'availability'='IN_APP'
            THEN s.provider='AUDIUS' AND s.can_stream
            ELSE s.provider::text=entry.value->>'provider' AND NOT s.can_stream AND s.external_url IS NOT NULL END
      ) THEN entry.value ELSE NULL END ORDER BY entry.position),'[]'::jsonb),
      'stale','[]'::jsonb
    )
    FROM jsonb_array_elements(snapshot) WITH ORDINALITY AS entry(value,position)
    WHERE entry.position>p_offset AND entry.position<=p_offset+p_limit
  );
END;
$$;

CREATE OR REPLACE FUNCTION public.edge_generation_candidates(
  p_genres text[], p_moods text[], p_excluded text[], p_genre_ids integer[], p_mood_ids integer[],
  p_kind text, p_target text, p_context_titles text[], p_pinned uuid[], p_limit integer,
  p_only_in_app boolean, p_instrumental boolean, p_verify_ids uuid[]
)
RETURNS TABLE(id uuid)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  WITH evidence AS (
    SELECT tg.track_id, 80 AS score
    FROM public.track_genres tg JOIN public.genres g ON g.id=tg.genre_id
    WHERE lower(g.name)=ANY(p_genres)
    UNION ALL
    SELECT tm.track_id, 60
    FROM public.track_moods tm JOIN public.moods m ON m.id=tm.mood_id
    WHERE lower(m.name)=ANY(p_moods)
    UNION ALL
    SELECT pt.track_id, 12
    FROM public.playlists p JOIN public.playlist_tracks pt ON pt.playlist_id=p.id
    WHERE p.is_editorial AND p.visibility='PUBLIC' AND p.published_at IS NOT NULL
      AND lower(btrim(split_part(p.title,':',1)))=ANY(p_context_titles)
    UNION ALL
    SELECT pinned.id, 20 FROM unnest(p_pinned) AS pinned(id)
    UNION ALL
    SELECT t.id, 1000 FROM public.tracks t WHERE p_kind='TRACK' AND lower(t.title)=p_target
    UNION ALL
    SELECT ta.track_id, 1000 FROM public.track_artists ta JOIN public.artists a ON a.id=ta.artist_id
    WHERE p_kind='ARTIST' AND lower(a.name)=p_target
    UNION ALL
    SELECT tg.track_id, 1 FROM public.track_genres tg
    WHERE tg.genre_id=ANY(p_genre_ids)
    UNION ALL
    SELECT tm.track_id, 1 FROM public.track_moods tm
    WHERE tm.mood_id=ANY(p_mood_ids)
    UNION ALL
    SELECT i.track_id, 1 FROM internal.verified_instrumentals i
    WHERE p_instrumental AND cardinality(p_genres)=0 AND cardinality(p_moods)=0
      AND cardinality(p_context_titles)=0 AND cardinality(p_genre_ids)=0 AND cardinality(p_mood_ids)=0
  )
  SELECT e.track_id FROM evidence e
  WHERE (p_kind NOT IN ('TRACK','ARTIST') OR e.score=1000)
    AND (p_verify_ids IS NULL OR e.track_id=ANY(p_verify_ids))
    AND (NOT p_instrumental OR EXISTS (
      SELECT 1 FROM internal.verified_instrumentals i WHERE i.track_id=e.track_id))
    AND (cardinality(p_genre_ids)=0 OR EXISTS (
      SELECT 1 FROM public.track_genres g WHERE g.track_id=e.track_id AND g.genre_id=ANY(p_genre_ids)))
    AND (cardinality(p_mood_ids)=0 OR EXISTS (
      SELECT 1 FROM public.track_moods m WHERE m.track_id=e.track_id AND m.mood_id=ANY(p_mood_ids)))
    AND NOT EXISTS (
      SELECT 1 FROM public.track_genres tg JOIN public.genres g ON g.id=tg.genre_id
      WHERE tg.track_id=e.track_id AND lower(g.name)=ANY(p_excluded))
    AND EXISTS (
      SELECT 1 FROM public.track_sources s WHERE s.track_id=e.track_id AND s.verified_at<=statement_timestamp()
        AND (NOT p_only_in_app OR (s.provider='AUDIUS' AND s.can_stream)))
  GROUP BY e.track_id
  ORDER BY EXISTS (
    SELECT 1 FROM public.track_sources s
    WHERE s.track_id=e.track_id AND s.provider='AUDIUS' AND s.can_stream
      AND s.verified_at<=statement_timestamp()
  ) DESC, bool_or(e.score IN (12,20)) DESC, sum(e.score) DESC, e.track_id
  LIMIT least(greatest(p_limit,1),240);
$$;
