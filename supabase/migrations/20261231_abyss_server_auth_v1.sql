-- AbyssAuth v1: zero-cost server-side identity binding + Vault-backed Ed25519 signing key storage.
CREATE TABLE IF NOT EXISTS public.server_auth_bindings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  server_id text NOT NULL CHECK (char_length(server_id) BETWEEN 3 AND 64),
  mc_username_key text NOT NULL CHECK (char_length(mc_username_key) BETWEEN 1 AND 32),
  mc_username text NOT NULL CHECK (char_length(mc_username) BETWEEN 1 AND 32),
  mc_uuid text,
  user_id uuid NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now(),
  last_verified_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (server_id, mc_username_key)
);

CREATE INDEX IF NOT EXISTS idx_server_auth_bindings_user ON public.server_auth_bindings(user_id);

ALTER TABLE public.server_auth_bindings ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.server_auth_bindings FROM anon, authenticated;
GRANT ALL ON TABLE public.server_auth_bindings TO service_role;

-- Read-only Vault getter for abyss-api Edge Function (service_role ONLY).
CREATE OR REPLACE FUNCTION public.get_abyss_server_auth_keypair()
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, vault, pg_temp
AS $$
DECLARE
  v_priv text;
  v_pub text;
  v_alg text;
BEGIN
  SELECT decrypted_secret INTO v_priv
  FROM vault.decrypted_secrets
  WHERE name = 'abyss_server_auth_private_key'
  LIMIT 1;

  SELECT decrypted_secret INTO v_pub
  FROM vault.decrypted_secrets
  WHERE name = 'abyss_server_auth_public_key'
  LIMIT 1;

  SELECT decrypted_secret INTO v_alg
  FROM vault.decrypted_secrets
  WHERE name = 'abyss_server_auth_alg'
  LIMIT 1;

  IF v_priv IS NULL OR v_pub IS NULL THEN
    RETURN jsonb_build_object('configured', false);
  END IF;

  RETURN jsonb_build_object(
    'configured', true,
    'alg', COALESCE(v_alg, 'Ed25519'),
    'privateKey', v_priv,
    'publicKey', v_pub
  );
END;
$$;

-- Write-once Vault initializer (never overwrites an existing signing key).
CREATE OR REPLACE FUNCTION public.init_abyss_server_auth_keypair(
  p_private_key text,
  p_public_key text,
  p_alg text DEFAULT 'Ed25519'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, vault, pg_temp
AS $$
DECLARE
  v_existing text;
BEGIN
  IF p_private_key IS NULL OR char_length(p_private_key) < 32 OR p_public_key IS NULL OR char_length(p_public_key) < 32 THEN
    RAISE EXCEPTION 'Invalid key material';
  END IF;

  -- Advisory lock prevents concurrent Edge Function cold starts from creating conflicting keys.
  PERFORM pg_advisory_xact_lock(914273551);

  SELECT decrypted_secret INTO v_existing
  FROM vault.decrypted_secrets
  WHERE name = 'abyss_server_auth_private_key'
  LIMIT 1;

  IF v_existing IS NULL THEN
    PERFORM vault.create_secret(p_private_key, 'abyss_server_auth_private_key', 'AbyssAuth signing private key (server-only, never exposed)');
    PERFORM vault.create_secret(p_public_key, 'abyss_server_auth_public_key', 'AbyssAuth signing public key (safe to distribute to Paper servers)');
    PERFORM vault.create_secret(COALESCE(NULLIF(p_alg, ''), 'Ed25519'), 'abyss_server_auth_alg', 'AbyssAuth ticket signature algorithm');
  END IF;

  RETURN public.get_abyss_server_auth_keypair();
END;
$$;

REVOKE ALL ON FUNCTION public.get_abyss_server_auth_keypair() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.get_abyss_server_auth_keypair() TO service_role;

REVOKE ALL ON FUNCTION public.init_abyss_server_auth_keypair(text, text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.init_abyss_server_auth_keypair(text, text, text) TO service_role;
