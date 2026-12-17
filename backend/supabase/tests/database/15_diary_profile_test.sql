BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions, pg_catalog;
SELECT plan(8);
CREATE TEMP TABLE sample ON COMMIT DROP AS SELECT gen_random_uuid() AS account,
  gen_random_uuid() AS other_id, gen_random_uuid() AS pin, gen_random_uuid() AS song,
  gen_random_uuid() AS entry, 'test_' || left(gen_random_uuid()::text, 8) AS nick;
GRANT SELECT ON sample TO anon, authenticated;
INSERT INTO auth.users(id, email) SELECT account, nick || '@example.org' FROM sample;
INSERT INTO auth.users(id, email) SELECT other_id, upper(nick) || '@example.net' FROM sample;
SELECT is((SELECT username::text FROM profiles JOIN sample ON id = other_id),
          (SELECT upper(nick) || '_2' FROM sample), 'Case insensitive collisions get suffixes');
SELECT internal.set_initial_profile_name(other_id, 'replacement@example.org') FROM sample;
SELECT is((SELECT username::text FROM profiles JOIN sample ON id = other_id),
          (SELECT upper(nick) || '_2' FROM sample), 'Existing name stays unchanged');
INSERT INTO tracks(id, title, duration_ms) SELECT song, 'Test', 125000 FROM sample;
INSERT INTO music_pins(id, owner_id, title, visibility, geom)
  SELECT pin, account, 'Home', 'PRIVATE', extensions.ST_GeogFromText('POINT(40 55)') FROM sample;
INSERT INTO storage.objects(bucket_id,name)
  SELECT 'soundscape-media', 'users/' || account || '/test.jpg' FROM sample;
CREATE TEMP TABLE payload ON COMMIT DROP AS SELECT jsonb_build_object(
  'id', entry, 'title','Trip', 'body','', 'eventDate','2026-12-15', 'musicPinId',pin,
  'latitude',55, 'longitude',40, 'locationName','Home', 'idempotencyKey',gen_random_uuid(),
  'trackIds',jsonb_build_array(song), 'photoPaths',jsonb_build_array('users/' || account || '/test.jpg')
) AS request FROM sample;
GRANT SELECT ON payload TO authenticated;
SET LOCAL ROLE anon;
SELECT is((SELECT public.get_public_profile(jsonb_build_object('profileId',account))->>'username' FROM sample),
  (SELECT nick FROM sample), 'Other viewers see initial name');
SELECT ok((SELECT NOT (public.get_public_profile(jsonb_build_object('profileId',account)) ? 'email') FROM sample),
  'No email in public profile');
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub', (SELECT account::text FROM sample), true);
SELECT throws_ok($$SELECT public.save_travel_event(request || '{"visibility":"PUBLIC"}'::jsonb) FROM payload$$,
  'PT422','INVALID_PIN_REFERENCE','Private pin cannot be exposed');
SELECT is((SELECT public.save_travel_event(request || '{"visibility":"PRIVATE"}'::jsonb)->>'visibility' FROM payload),
  'PRIVATE','Private retry succeeds with same photo and no text');
SELECT is((SELECT public.save_travel_event(request || '{"visibility":"PRIVATE"}'::jsonb)->>'revision' FROM payload),
  '1','Retry is idempotent');
RESET ROLE;
UPDATE music_pins SET visibility = 'PUBLIC' FROM sample WHERE id = pin;
SET LOCAL ROLE authenticated;
SELECT is((SELECT public.save_travel_event(request || jsonb_build_object('visibility','PUBLIC',
  'idempotencyKey',gen_random_uuid(),'expectedRevision',1))->>'visibility' FROM payload),
  'PUBLIC','Publication succeeds with public pin');
SELECT * FROM finish();
ROLLBACK;
