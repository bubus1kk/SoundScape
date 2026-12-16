-- Derive the public initial name once. Never expose auth.users to profile readers.
CREATE FUNCTION internal.set_initial_profile_name(account uuid, address text)
RETURNS void LANGUAGE plpgsql SET search_path = '' AS $$
DECLARE
  base text := btrim(split_part(address, '@', 1));
  suffix text := '';
  attempt integer := 1;
BEGIN
  IF nullif(base, '') IS NULL OR position('@' in address) = 0 THEN RETURN; END IF;
  LOOP
    BEGIN
      UPDATE public.profiles
      SET username = left(base, 40 - char_length(suffix)) || suffix
      WHERE id = account AND username = 'u_' || replace(account::text, '-', '');
      RETURN;
    EXCEPTION WHEN unique_violation THEN
      attempt := attempt + 1;
      suffix := '_' || attempt::text;
    END;
  END LOOP;
END;
$$;
REVOKE ALL ON FUNCTION internal.set_initial_profile_name(uuid, text) FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION internal.handle_new_user()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
BEGIN
  PERFORM internal.initialize_profile(NEW.id);
  PERFORM internal.set_initial_profile_name(NEW.id, NEW.email);
  RETURN NEW;
END;
$$;

DO $$
DECLARE existing record;
BEGIN
  FOR existing IN
    SELECT p.id, u.email FROM public.profiles p JOIN auth.users u ON u.id = p.id
    WHERE p.username = 'u_' || replace(p.id::text, '-', '') AND u.email IS NOT NULL
    ORDER BY p.created_at, p.id
  LOOP
    PERFORM internal.set_initial_profile_name(existing.id, existing.email);
  END LOOP;
END;
$$;
