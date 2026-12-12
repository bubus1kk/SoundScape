-- Additive public projection for Discovery. An ID query revalidates a prepared candidate.
CREATE FUNCTION public.get_discovery_candidates("limit" integer, "offset" integer, "placeId" uuid DEFAULT NULL)
RETURNS jsonb
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  WITH public_places AS (
    SELECT p.id, 'CITY'::text AS kind, p.title,
      extensions.ST_Y(p.geom::extensions.geometry) AS latitude,
      extensions.ST_X(p.geom::extensions.geometry) AS longitude,
      p.description, pl.id AS playlist_id, coalesce(pl.cover_path, p.cover_path) AS cover_path
    FROM public.places p
    LEFT JOIN LATERAL internal.published_editorial_at(p.id) pl ON true
    WHERE p.is_published AND ($3 IS NULL OR p.id = $3)
    UNION ALL
    SELECT p.id, 'PIN', p.title, extensions.ST_Y(p.geom::extensions.geometry),
      extensions.ST_X(p.geom::extensions.geometry), p.description, NULL::uuid, NULL::text
    FROM public.music_pins p
    WHERE p.visibility = 'PUBLIC' AND ($3 IS NULL OR p.id = $3)
  ), eligible AS (
    SELECT v.id, v.kind, v.title, v.latitude, v.longitude, v.description,
      v.playlist_id AS "playlistId", v.cover_path AS "coverPath",
      (c.place_id IS NOT NULL) AS "isEditorialCity", pin.ids AS "discoveryTrackIds"
    FROM public_places v
    LEFT JOIN internal.editorial_cities() c
      ON v.kind = 'CITY' AND c.place_id = v.id AND c.map_visible
    LEFT JOIN LATERAL (
      SELECT array_agg(link.track_id ORDER BY link.position) AS ids
      FROM (
        SELECT pt.track_id, pt.position
        FROM public.pin_tracks pt
        WHERE v.kind = 'PIN' AND pt.pin_id = v.id
          AND EXISTS (SELECT FROM public.track_sources s
                      WHERE s.track_id = pt.track_id AND s.verified_at IS NOT NULL)
        ORDER BY pt.position LIMIT 12
      ) link
    ) pin ON true
    WHERE (
      (v.kind = 'CITY' AND (c.place_id IS NOT NULL OR v.playlist_id IS NOT NULL))
      OR (v.kind = 'PIN' AND pin.ids IS NOT NULL)
    )
    ORDER BY "isEditorialCity" DESC, v.id, v.kind
    LIMIT least(greatest($1, 1), 100) + 1 OFFSET greatest($2, 0)
  ), page AS (
    SELECT * FROM eligible ORDER BY "isEditorialCity" DESC, id, kind LIMIT least(greatest($1, 1), 100)
  )
  SELECT jsonb_build_object(
    'items', coalesce((SELECT jsonb_agg(to_jsonb(page) ORDER BY page."isEditorialCity" DESC, page.id, page.kind)
      FROM page), '[]'::jsonb),
    'hasMore', (SELECT count(*) FROM eligible) > least(greatest($1, 1), 100),
    'limit', least(greatest($1, 1), 100), 'offset', greatest($2, 0)
  );
$$;

REVOKE ALL ON FUNCTION public.get_discovery_candidates(integer, integer, uuid)
  FROM PUBLIC, anon, authenticated, service_role;
GRANT EXECUTE ON FUNCTION public.get_discovery_candidates(integer, integer, uuid) TO anon, authenticated;
NOTIFY pgrst, 'reload schema';
