-- Synthetic catalog only. The runner checks the dedicated server and migration count.
BEGIN;
INSERT INTO public.genres(id,name) VALUES (30100,'Jazz'),(30101,'Close QA unmatched genre') ON CONFLICT DO NOTHING;
INSERT INTO public.moods(id,name) VALUES (30100,'Peaceful') ON CONFLICT DO NOTHING;
INSERT INTO public.tags(id,name) VALUES (30100,'Close QA tag') ON CONFLICT DO NOTHING;
INSERT INTO public.artists(id,name)
VALUES ('cc010000-0000-4000-8000-000000000001','Closure Fixture Ensemble') ON CONFLICT DO NOTHING;
INSERT INTO public.places(id,title,country_code,description,geom,is_published) VALUES
 ('11119876-2222-4222-8222-222222222222','NETWORK-DATA local city','DE','Fixture',
  extensions.ST_SetSRID(extensions.ST_MakePoint(13.41,52.52),4326)::extensions.geography,true),
 ('cc010000-0000-4000-8000-000000000002','Berlin','DE','Closure Fixture city',
  extensions.ST_SetSRID(extensions.ST_MakePoint(13.4,52.5),4326)::extensions.geography,true),
 ('cc010000-0000-4000-8000-000000000003','Closure Fixture square','DE','Synthetic search place',
  extensions.ST_SetSRID(extensions.ST_MakePoint(13.4,52.5),4326)::extensions.geography,true)
ON CONFLICT DO NOTHING;
INSERT INTO public.tracks(id,title,duration_ms)
VALUES ('11119876-1111-4111-8111-111111111111','NETWORK-DATA local track',32000) ON CONFLICT DO NOTHING;
INSERT INTO public.track_sources(track_id,provider,provider_track_id,external_url,verified_at)
VALUES ('11119876-1111-4111-8111-111111111111','BANDCAMP','network-data-01-fixture',
        'https://fixture.bandcamp.com/track/network-data-local',now()) ON CONFLICT DO NOTHING;
WITH fixture AS (SELECT n, ('cc010000-0000-4000-8001-' || lpad(n::text,12,'0'))::uuid AS id
                 FROM generate_series(1,12) n)
INSERT INTO public.tracks(id,title,duration_ms) SELECT id,'Closure Fixture Track ' || n,90000 FROM fixture
ON CONFLICT DO NOTHING;
WITH fixture AS (SELECT n, ('cc010000-0000-4000-8001-' || lpad(n::text,12,'0'))::uuid AS id
                 FROM generate_series(1,12) n)
INSERT INTO public.track_sources(track_id,provider,provider_track_id,external_url,can_stream,verified_at)
SELECT id,CASE WHEN n<=10 THEN 'AUDIUS' ELSE 'BANDCAMP' END,'CloseFixture' || n,
       CASE WHEN n>10 THEN 'https://fixture.bandcamp.com/track/close-fixture-' || n END,n<=10,clock_timestamp()
FROM fixture ON CONFLICT (provider,provider_track_id) DO UPDATE SET verified_at=EXCLUDED.verified_at;
INSERT INTO public.track_artists(track_id,artist_id,credit_order)
SELECT id,'cc010000-0000-4000-8000-000000000001',1 FROM public.tracks
WHERE title LIKE 'Closure Fixture Track %' ON CONFLICT DO NOTHING;
INSERT INTO public.track_genres(track_id,genre_id)
SELECT id,(SELECT id FROM public.genres WHERE name='Jazz') FROM public.tracks
WHERE title LIKE 'Closure Fixture Track %' ON CONFLICT DO NOTHING;
INSERT INTO public.track_moods(track_id,mood_id)
SELECT id,(SELECT id FROM public.moods WHERE name='Peaceful') FROM public.tracks
WHERE title LIKE 'Closure Fixture Track %' ON CONFLICT DO NOTHING;
COMMIT;
