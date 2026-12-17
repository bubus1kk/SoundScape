BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions, pg_catalog;
SELECT plan(12);

SELECT ok(has_function_privilege('anon', 'public.get_discovery_candidates(integer,integer,uuid)', 'EXECUTE'),
  'Guest can call the public projection');
SELECT ok(has_function_privilege('authenticated', 'public.get_discovery_candidates(integer,integer,uuid)', 'EXECUTE'),
  'Authenticated clients can call the public projection');
SELECT ok(NOT has_function_privilege('service_role', 'public.get_discovery_candidates(integer,integer,uuid)', 'EXECUTE'),
  'The service role did not inherit execution from default grants');
SELECT ok((SELECT bool_and(relrowsecurity) FROM pg_class WHERE oid IN (
  'public.places'::regclass, 'public.music_pins'::regclass, 'public.pin_tracks'::regclass,
  'public.track_sources'::regclass)), 'Source tables retain RLS');

CREATE TEMP TABLE discovery_fixture ON COMMIT DROP AS
SELECT gen_random_uuid() AS owner, gen_random_uuid() AS editorial, gen_random_uuid() AS ordinary,
       gen_random_uuid() AS unpublished, gen_random_uuid() AS public_pin, gen_random_uuid() AS private_pin,
       gen_random_uuid() AS silent_pin, gen_random_uuid() AS track;
GRANT SELECT ON discovery_fixture TO anon, authenticated;

-- Avoid colliding with an existing roster in a seeded test database.
UPDATE public.places SET title = 'Discovery displaced fixture ' || id
WHERE (country_code = 'NZ' AND lower(btrim(title)) IN ('wellington','веллингтон'))
   OR (country_code = 'AU' AND lower(btrim(title)) IN ('canberra','канберра'));
INSERT INTO auth.users(id) SELECT owner FROM discovery_fixture;
INSERT INTO public.places(id,title,country_code,geom,is_published)
SELECT editorial,'Wellington','NZ',extensions.ST_GeogFromText('POINT(174.77 -41.29)'),true FROM discovery_fixture
UNION ALL SELECT ordinary,'Discovery ordinary','NZ',extensions.ST_GeogFromText('POINT(174.7 -41.2)'),true
FROM discovery_fixture
UNION ALL SELECT unpublished,'Canberra','AU',extensions.ST_GeogFromText('POINT(149.13 -35.28)'),false
FROM discovery_fixture;

INSERT INTO public.music_pins(id,owner_id,title,geom,visibility)
SELECT public_pin,owner,'Discovery valid',extensions.ST_GeogFromText('POINT(1 1)'),'PUBLIC' FROM discovery_fixture
UNION ALL SELECT private_pin,owner,'Discovery private',extensions.ST_GeogFromText('POINT(2 2)'),'PRIVATE'
FROM discovery_fixture
UNION ALL SELECT silent_pin,owner,'Discovery silent',extensions.ST_GeogFromText('POINT(3 3)'),'PUBLIC'
FROM discovery_fixture;
INSERT INTO public.tracks(id,title,duration_ms) SELECT track,'Discovery synthetic track',1000 FROM discovery_fixture;
INSERT INTO public.track_sources(track_id,provider,provider_track_id,external_url,can_stream,verified_at)
SELECT track,'AUDIUS',track::text,'https://audius.co/test-artist/test-track',false,now() FROM discovery_fixture;
INSERT INTO public.pin_tracks(pin_id,track_id,position)
SELECT public_pin,track,1 FROM discovery_fixture UNION ALL SELECT private_pin,track,1 FROM discovery_fixture;

SET LOCAL ROLE anon;
SELECT is(public.get_discovery_candidates(1,0,editorial)#>>'{items,0,isEditorialCity}', 'true',
  'Published editorial city without playlist is eligible') FROM discovery_fixture;
SELECT is(jsonb_array_length(public.get_discovery_candidates(1,0,ordinary)->'items'),0,
  'Ordinary city does not inherit the editorial exception') FROM discovery_fixture;
SELECT is(jsonb_array_length(public.get_discovery_candidates(1,0,unpublished)->'items'),0,
  'Unpublished editorial city cannot be revalidated') FROM discovery_fixture;
SELECT is(public.get_discovery_candidates(1,0,public_pin)#>>'{items,0,discoveryTrackIds,0}',track::text,
  'Public pin has a verified track candidate') FROM discovery_fixture;
SELECT is(jsonb_array_length(public.get_discovery_candidates(1,0,silent_pin)->'items'),0,
  'Pin without verified music is excluded') FROM discovery_fixture;
RESET ROLE;
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub',(SELECT owner::text FROM discovery_fixture),true);
SELECT is(jsonb_array_length(public.get_discovery_candidates(1,0,private_pin)->'items'),0,
  'Private pin cannot be selected even by its owner') FROM discovery_fixture;
RESET ROLE;
UPDATE public.places SET is_published=false WHERE id=(SELECT editorial FROM discovery_fixture);
UPDATE public.music_pins SET visibility='PRIVATE' WHERE id=(SELECT public_pin FROM discovery_fixture);
SET LOCAL ROLE anon;
SELECT is(jsonb_array_length(public.get_discovery_candidates(1,0,editorial)->'items'),0,
  'Previously prepared city is now unpublished') FROM discovery_fixture;
SELECT is(jsonb_array_length(public.get_discovery_candidates(1,0,public_pin)->'items'),0,
  'Previously prepared pin is now private') FROM discovery_fixture;
SELECT * FROM finish();
ROLLBACK;
