ALTER TABLE public.music_journeys ADD COLUMN description text
  CHECK (char_length(description) <= 2000);

CREATE OR REPLACE FUNCTION internal.journey_detail(p_id uuid)
RETURNS jsonb LANGUAGE sql STABLE SECURITY DEFINER SET search_path = '' AS $$
  SELECT jsonb_build_object('id', j.id, 'ownerId', j.owner_id, 'title', j.title, 'description', j.description,
    'playlistId', CASE WHEN internal.can_read_playlist(j.playlist_id) THEN j.playlist_id END,
    'visibility', j.visibility, 'revision', j.revision)
    || internal.journey_stop_state(j.id, false)
    || internal.journey_durations(CASE WHEN internal.can_read_playlist(j.playlist_id) THEN j.playlist_id END)
  FROM public.music_journeys j WHERE j.id = p_id;
$$;

-- Keep the existing revision, visibility and stop checks under the same mutation receipt.
ALTER FUNCTION internal.save_music_journey(jsonb) RENAME TO save_journey_route;
CREATE FUNCTION internal.save_music_journey(jsonb)
RETURNS jsonb LANGUAGE plpgsql VOLATILE SECURITY DEFINER SET search_path = '' AS $$
DECLARE
  req jsonb := $1;
  saved uuid;
BEGIN
  PERFORM internal.require_user();
  IF char_length(req->>'description') > 2000 THEN
    PERFORM internal.fail('PT422','DESCRIPTION_TOO_LONG');
  END IF;
  IF req->'newTrackIds' IS NOT NULL AND req->'newTrackIds' <> 'null'::jsonb THEN
    IF req->>'visibility' NOT IN ('PRIVATE','PUBLIC') OR req->>'playlistId' IS NULL OR jsonb_array_length(req->'newTrackIds') NOT BETWEEN 1 AND 100 THEN
      PERFORM internal.fail('PT422','INVALID_TRACK_COUNT');
    END IF;
    PERFORM internal.save_playlist(jsonb_build_object(
      'playlistId',req->'playlistId','title',req->'title',
      'visibility',req->>'visibility',
      'trackIds',req->'newTrackIds','genreIds','[]'::jsonb,'tagIds','[]'::jsonb));
  END IF;
  saved := (internal.save_journey_route(req)->>'id')::uuid;
  IF req ? 'description' THEN
    UPDATE public.music_journeys SET description = nullif(btrim(req->>'description'),'') WHERE id=saved;
  END IF;
  RETURN internal.journey_detail(saved);
END;
$$;
REVOKE ALL ON FUNCTION internal.save_music_journey(jsonb) FROM PUBLIC, anon, authenticated;
