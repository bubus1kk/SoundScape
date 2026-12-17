-- A successful stream probe cannot grant or erase separately reviewed rights.
-- A restricted or withdrawn recording loses both until another explicit review.
CREATE OR REPLACE FUNCTION public.edge_mark_streamable(p_track uuid, p_provider_id text, p_allowed boolean)
RETURNS void LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = '' AS $$
BEGIN
  UPDATE public.track_sources
  SET can_stream = coalesce(p_allowed, false),
      can_cache = p_allowed IS TRUE AND can_cache,
      can_download = p_allowed IS TRUE AND can_download,
      verified_at = CASE WHEN p_allowed IS NOT NULL THEN now() END
  WHERE track_id = p_track AND provider = 'AUDIUS' AND provider_track_id = p_provider_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'UNKNOWN_SOURCE' USING ERRCODE = '22023'; END IF;
END;
$$;
