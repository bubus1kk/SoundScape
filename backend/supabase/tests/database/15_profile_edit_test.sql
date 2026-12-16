BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions, pg_catalog;
SELECT plan(10);
CREATE TEMP TABLE actors AS SELECT gen_random_uuid() AS owner, gen_random_uuid() AS other;
GRANT SELECT ON actors TO authenticated;
INSERT INTO auth.users(id) SELECT owner FROM actors UNION ALL SELECT other FROM actors;
INSERT INTO storage.objects(bucket_id,name)
SELECT 'soundscape-media','users/' || owner || '/' || file FROM actors CROSS JOIN (VALUES ('a.png'),('b.png')) t(file);
SELECT ok(NOT has_function_privilege('anon','public.update_my_profile(jsonb)','EXECUTE'), 'No guest write');
SELECT ok(NOT has_column_privilege('authenticated','public.profiles','bio','UPDATE'), 'No direct bio write');
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub',owner::text,true) FROM actors;
SELECT is(public.get_my_profile('{}')->>'bio',NULL::text,'Existing profile has no bio');
SELECT is(public.update_my_profile(jsonb_build_object('bio',' Jazz ','avatarPath','users/'||owner||'/a.png'))->>'bio',
  'Jazz','Save both') FROM actors;
SELECT is(public.update_my_profile(jsonb_build_object('avatarPath','users/'||owner||'/b.png'))->>'bio',
  'Jazz','Replace preserves omitted bio') FROM actors;
SELECT is(public.get_public_profile(jsonb_build_object('profileId',owner))->>'avatarVersion',
  md5('users/'||owner||'/b.png'),'Public version follows replacement') FROM actors;
SELECT throws_ok($$SELECT public.update_my_profile(jsonb_build_object('bio', repeat('x',301)))$$,
  'PT422','INVALID_PROFILE','Length limit');
SELECT set_config('request.jwt.claim.sub',other::text,true) FROM actors;
SELECT throws_ok($$SELECT public.update_my_profile(jsonb_build_object('profileId',owner,'bio','foreign')) FROM actors$$,
  'PT422','INVALID_PROFILE','Cannot target another account');
SELECT is(public.get_public_profile(jsonb_build_object('profileId',owner))->>'bio','Jazz','Foreign bio unchanged') FROM actors;
SELECT set_config('request.jwt.claim.sub',owner::text,true) FROM actors;
SELECT ok(public.update_my_profile('{"bio":null,"avatarPath":null}') @> '{"bio":null,"avatarPath":null}'::jsonb,
  'Remove both');
SELECT * FROM finish();
ROLLBACK;
