ALTER TABLE public.profiles ADD COLUMN bio text CHECK (char_length(bio) <= 300);

CREATE OR REPLACE FUNCTION public.get_my_profile(jsonb)
RETURNS jsonb LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE
  caller uuid := internal.require_user();
  result jsonb;
BEGIN
  SELECT jsonb_build_object('id', p.id, 'username', p.username, 'bio', p.bio,
      'avatarVersion', md5(p.avatar_path), 'role', p.role_code,
      'avatarPath', p.avatar_path, 'createdAt', p.created_at)
    INTO result FROM public.profiles p WHERE p.id = caller;
  IF NOT FOUND THEN PERFORM internal.fail('PT404', 'PROFILE_NOT_FOUND'); END IF;
  RETURN result;
END;
$$;

CREATE OR REPLACE FUNCTION public.update_my_profile(jsonb)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER SET search_path = '' AS $$
DECLARE
  caller uuid := internal.require_user();
  new_username text := btrim($1->>'username');
  new_bio text := nullif(btrim($1->>'bio', E' \t\r\n'), '');
  new_avatar text := $1->>'avatarPath';
BEGIN
  PERFORM internal.assert_object($1);
  IF ($1 - 'username' - 'avatarPath' - 'bio') <> '{}'::jsonb
      OR (NOT ($1 ? 'username') AND NOT ($1 ? 'avatarPath') AND NOT ($1 ? 'bio'))
      OR ($1 ? 'bio' AND (jsonb_typeof($1->'bio') NOT IN ('string', 'null')
          OR char_length(new_bio) > 300))
      OR ($1 ? 'username' AND (jsonb_typeof($1->'username') IS DISTINCT FROM 'string'
          OR char_length(new_username) NOT BETWEEN 1 AND 40))
      OR ($1 ? 'avatarPath' AND jsonb_typeof($1->'avatarPath') NOT IN ('string', 'null')) THEN
    PERFORM internal.fail('PT422', 'INVALID_PROFILE');
  END IF;
  PERFORM internal.assert_media(new_avatar, caller);
  UPDATE public.profiles p SET
    bio = CASE WHEN $1 ? 'bio' THEN new_bio ELSE p.bio END,
    username = CASE WHEN $1 ? 'username' THEN new_username ELSE p.username END,
    avatar_path = CASE WHEN $1 ? 'avatarPath' THEN new_avatar ELSE p.avatar_path END
  WHERE p.id = caller;
  RETURN public.get_my_profile('{}'::jsonb);
EXCEPTION WHEN unique_violation THEN
  PERFORM internal.fail('PT409', 'USERNAME_TAKEN');
  RETURN NULL;
END;
$$;

CREATE OR REPLACE FUNCTION public.get_public_profile(jsonb)
RETURNS jsonb LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE
  target uuid := ($1->>'profileId')::uuid;
  profile jsonb;
BEGIN
  SELECT jsonb_build_object('id', p.id, 'username', p.username, 'bio', p.bio,
      'avatarVersion', md5(p.avatar_path), 'hasAvatar', p.avatar_path IS NOT NULL)
    INTO profile FROM public.profiles p WHERE p.id = target;
  IF NOT FOUND THEN PERFORM internal.fail('PT404', 'PROFILE_NOT_FOUND'); END IF;
  RETURN profile;
END;
$$;
