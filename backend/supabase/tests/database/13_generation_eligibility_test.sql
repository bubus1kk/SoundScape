BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions, pg_catalog;
SELECT plan(9);

SELECT ok((SELECT relrowsecurity FROM pg_class WHERE oid='internal.verified_instrumentals'::regclass),
  'RLS on recording evidence');
SELECT ok(NOT has_table_privilege('authenticated','internal.verified_instrumentals','SELECT,INSERT,UPDATE,DELETE')
  AND NOT has_table_privilege('anon','internal.verified_instrumentals','SELECT,INSERT,UPDATE,DELETE')
  AND NOT has_table_privilege('service_role','internal.verified_instrumentals','INSERT,UPDATE,DELETE'),
  'clients and automatic imports cannot create confirmations');
SELECT ok(NOT has_function_privilege('anon','public.edge_generation_candidates(text[],text[],text[],integer[],integer[],text,text,text[],uuid[],integer,boolean,boolean,uuid[])','EXECUTE')
  AND NOT has_function_privilege('authenticated','public.edge_generation_candidates(text[],text[],text[],integer[],integer[],text,text,text[],uuid[],integer,boolean,boolean,uuid[])','EXECUTE')
  AND has_function_privilege('service_role','public.edge_generation_candidates(text[],text[],text[],integer[],integer[],text,text,text[],uuid[],integer,boolean,boolean,uuid[])','EXECUTE'),
  'candidate retrieval is service only');

CREATE TEMP TABLE recordings AS
SELECT * FROM public.edge_import_audius_batch('[
 {"id":"SS11a","title":"Instrumental only","artist":"SS11 artist","durationMs":50000,"permalink":"https://audius.co/fixture/a","genre":"SS11 Jazz","canStream":true},
 {"id":"SS11b","title":"SS11 B","artist":"SS11 artist","durationMs":51000,"permalink":"https://audius.co/fixture/b","genre":"SS11 Jazz","canStream":true},
 {"id":"SS11c","title":"SS11 C","artist":"SS11 artist","durationMs":52000,"permalink":"https://audius.co/fixture/c","genre":"SS11 Jazz","canStream":false}
]'::jsonb);
CREATE FUNCTION pg_temp.candidates(strict boolean, in_app boolean, ids uuid[] DEFAULT NULL)
RETURNS SETOF uuid LANGUAGE sql AS $$
 SELECT id FROM public.edge_generation_candidates(ARRAY['ss11 jazz'],'{}','{}','{}','{}','GENRE','','{}','{}',240,in_app,strict,ids)
$$;
SELECT is((SELECT count(*) FROM pg_temp.candidates(false,false)),3::bigint,'all verified sources');
SELECT is_empty('SELECT * FROM pg_temp.candidates(true,false)','instrumental title alone cannot qualify');
INSERT INTO internal.verified_instrumentals SELECT id,now(),'pgTAP fixture' FROM recordings WHERE provider_track_id<>'SS11a';
SELECT is((SELECT count(*) FROM pg_temp.candidates(true,false)),2::bigint,'only confirmed recordings');
SELECT is((SELECT * FROM pg_temp.candidates(true,true)),(SELECT id FROM recordings WHERE provider_track_id='SS11b'),
  'external recording excluded');
SELECT is_empty('SELECT * FROM pg_temp.candidates(true,true,ARRAY(SELECT id FROM recordings WHERE provider_track_id=''SS11a''))',
  'reread restricted to shortlist');
DELETE FROM internal.verified_instrumentals WHERE track_id IN (SELECT id FROM recordings);
SELECT is_empty('SELECT * FROM pg_temp.candidates(true,true,ARRAY(SELECT id FROM recordings))','revocation enforced');
SELECT * FROM finish();
ROLLBACK;
