-- Abyss SecureAuth v2: Complete Universal Authentication Schema (9 tables + atomic RPCs + RLS).
-- Reuses existing public.users and Supabase Vault Ed25519 signing keys.

-- 1. auth_accounts
CREATE TABLE IF NOT EXISTS public.auth_accounts (
  id uuid PRIMARY KEY REFERENCES public.users(id) ON DELETE CASCADE,
  role text NOT NULL DEFAULT 'user' CHECK (role IN ('user', 'admin')),
  status text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'restricted', 'suspended')),
  last_login_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 2. auth_identities
CREATE TABLE IF NOT EXISTS public.auth_identities (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  account_id uuid NOT NULL REFERENCES public.auth_accounts(id) ON DELETE CASCADE,
  route text NOT NULL CHECK (route IN ('microsoft', 'abyss')),
  server_scope text NOT NULL DEFAULT '*' CHECK (char_length(server_scope) BETWEEN 1 AND 64),
  mc_uuid text,
  mc_username text NOT NULL CHECK (char_length(mc_username) BETWEEN 1 AND 24),
  mc_username_key text NOT NULL CHECK (char_length(mc_username_key) BETWEEN 1 AND 24),
  verified boolean NOT NULL DEFAULT false,
  verified_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (server_scope, mc_username_key)
);
CREATE INDEX IF NOT EXISTS idx_auth_identities_account ON public.auth_identities(account_id);
CREATE INDEX IF NOT EXISTS idx_auth_identities_uuid ON public.auth_identities(mc_uuid) WHERE mc_uuid IS NOT NULL;

-- 3. auth_devices
CREATE TABLE IF NOT EXISTS public.auth_devices (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  account_id uuid NOT NULL REFERENCES public.auth_accounts(id) ON DELETE CASCADE,
  device_name text NOT NULL CHECK (char_length(device_name) BETWEEN 1 AND 80),
  device_type text NOT NULL CHECK (device_type IN ('launcher_pc', 'launcher_android', 'mod_fabric', 'mod_forge', 'website', 'other')),
  fingerprint_hash text,
  revoked_at timestamptz,
  last_seen_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_devices_account ON public.auth_devices(account_id);

-- 4. auth_sessions (NEVER stores raw access/refresh tokens — SHA-256 hash only)
CREATE TABLE IF NOT EXISTS public.auth_sessions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  account_id uuid NOT NULL REFERENCES public.auth_accounts(id) ON DELETE CASCADE,
  device_id uuid REFERENCES public.auth_devices(id) ON DELETE SET NULL,
  source text NOT NULL CHECK (source IN ('launcher', 'mod', 'website', 'official')),
  token_hash text NOT NULL UNIQUE CHECK (char_length(token_hash) = 64),
  client_version text,
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz,
  last_seen_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_sessions_account_active ON public.auth_sessions(account_id) WHERE revoked_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_auth_sessions_expires ON public.auth_sessions(expires_at);

-- 5. auth_challenges (Website connection-code & Auth Limbo challenges)
CREATE TABLE IF NOT EXISTS public.auth_challenges (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code text NOT NULL UNIQUE CHECK (char_length(code) BETWEEN 6 AND 16),
  connection_id text NOT NULL UNIQUE CHECK (char_length(connection_id) BETWEEN 8 AND 80),
  server_id text NOT NULL CHECK (char_length(server_id) BETWEEN 3 AND 64),
  server_name text NOT NULL DEFAULT 'Abyss Server',
  mc_username text NOT NULL CHECK (char_length(mc_username) BETWEEN 1 AND 24),
  mc_uuid text,
  poll_token_hash text NOT NULL CHECK (char_length(poll_token_hash) = 64),
  state text NOT NULL DEFAULT 'WAITING_FOR_LOGIN' CHECK (state IN ('WAITING_FOR_LOGIN', 'ACCOUNT_VERIFIED', 'VERIFYING_CONNECTION', 'SUCCESS', 'FAILED', 'EXPIRED', 'REVOKED')),
  verified_account_id uuid REFERENCES public.auth_accounts(id) ON DELETE SET NULL,
  verified_session_id uuid REFERENCES public.auth_sessions(id) ON DELETE SET NULL,
  issued_ticket_json jsonb,
  error_message text,
  expires_at timestamptz NOT NULL,
  consumed_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_challenges_state_exp ON public.auth_challenges(state, expires_at);

-- 6. auth_credentials (issued Ed25519 jti registry for single-use + revocation)
CREATE TABLE IF NOT EXISTS public.auth_credentials (
  jti text PRIMARY KEY CHECK (char_length(jti) BETWEEN 16 AND 64),
  account_id uuid NOT NULL REFERENCES public.auth_accounts(id) ON DELETE CASCADE,
  session_id uuid REFERENCES public.auth_sessions(id) ON DELETE SET NULL,
  device_id uuid REFERENCES public.auth_devices(id) ON DELETE SET NULL,
  server_id text NOT NULL,
  mc_username text NOT NULL,
  mc_uuid text,
  method text NOT NULL CHECK (method IN ('launcher', 'mod', 'website', 'official')),
  kid text NOT NULL,
  issued_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  consumed_at timestamptz,
  revoked_at timestamptz
);
CREATE INDEX IF NOT EXISTS idx_auth_credentials_session ON public.auth_credentials(session_id) WHERE revoked_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_auth_credentials_exp ON public.auth_credentials(expires_at);

-- 7. auth_attempts (privacy-preserving SHA-256 ip_hash only)
CREATE TABLE IF NOT EXISTS public.auth_attempts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  server_id text NOT NULL,
  connection_id text,
  ip_hash text,
  mc_username text,
  account_id uuid REFERENCES public.auth_accounts(id) ON DELETE SET NULL,
  source text CHECK (source IN ('launcher', 'mod', 'dual', 'website', 'official', 'none')),
  outcome text NOT NULL CHECK (outcome IN ('AUTHENTICATED', 'REJECTED', 'EXPIRED', 'REVOKED', 'MISMATCH', 'DISCONNECTED', 'RATE_LIMITED', 'FAILED')),
  reason text,
  latency_ms integer,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_attempts_created ON public.auth_attempts(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_auth_attempts_outcome ON public.auth_attempts(outcome, created_at DESC);

-- 8. auth_restrictions (temporary/permanent bans & restrictions)
CREATE TABLE IF NOT EXISTS public.auth_restrictions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  target_type text NOT NULL CHECK (target_type IN ('ip_hash', 'account', 'mc_username')),
  target_value text NOT NULL,
  reason text NOT NULL,
  strikes integer NOT NULL DEFAULT 1,
  active boolean NOT NULL DEFAULT true,
  expires_at timestamptz,
  created_by uuid REFERENCES public.auth_accounts(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (target_type, target_value)
);
CREATE INDEX IF NOT EXISTS idx_auth_restrictions_active ON public.auth_restrictions(target_type, target_value) WHERE active = true;

-- 9. auth_audit_logs (NO raw tokens, passwords, or private keys ever stored)
CREATE TABLE IF NOT EXISTS public.auth_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  actor_account_id uuid REFERENCES public.auth_accounts(id) ON DELETE SET NULL,
  event_type text NOT NULL,
  severity text NOT NULL DEFAULT 'info' CHECK (severity IN ('info', 'warn', 'critical')),
  server_id text,
  target_ref text,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_audit_logs_created ON public.auth_audit_logs(created_at DESC);

-- Lock down ALL 9 tables: RLS ON, zero anon/authenticated direct access, service_role only.
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'auth_accounts', 'auth_identities', 'auth_devices', 'auth_sessions',
    'auth_challenges', 'auth_credentials', 'auth_attempts', 'auth_restrictions',
    'auth_audit_logs'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', tbl);
    EXECUTE format('REVOKE ALL ON TABLE public.%I FROM anon, authenticated', tbl);
    EXECUTE format('GRANT ALL ON TABLE public.%I TO service_role', tbl);
  END LOOP;
END $$;

-- Atomic single-use credential consumption RPC (race-safe)
CREATE OR REPLACE FUNCTION public.consume_auth_credential(p_jti text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_row public.auth_credentials%ROWTYPE;
  v_sess_revoked timestamptz;
BEGIN
  SELECT * INTO v_row FROM public.auth_credentials WHERE jti = p_jti FOR UPDATE;
  IF NOT FOUND THEN
    RETURN jsonb_build_object('ok', false, 'code', 'NOT_FOUND');
  END IF;
  IF v_row.revoked_at IS NOT NULL THEN
    RETURN jsonb_build_object('ok', false, 'code', 'REVOKED');
  END IF;
  IF v_row.expires_at <= now() THEN
    RETURN jsonb_build_object('ok', false, 'code', 'EXPIRED');
  END IF;
  IF v_row.consumed_at IS NOT NULL THEN
    RETURN jsonb_build_object('ok', false, 'code', 'REPLAY');
  END IF;
  IF v_row.session_id IS NOT NULL THEN
    SELECT revoked_at INTO v_sess_revoked FROM public.auth_sessions WHERE id = v_row.session_id;
    IF v_sess_revoked IS NOT NULL THEN
      RETURN jsonb_build_object('ok', false, 'code', 'SESSION_REVOKED');
    END IF;
  END IF;

  UPDATE public.auth_credentials SET consumed_at = now() WHERE jti = p_jti;
  RETURN jsonb_build_object(
    'ok', true,
    'jti', v_row.jti,
    'accountId', v_row.account_id,
    'sessionId', v_row.session_id,
    'serverId', v_row.server_id,
    'mcUsername', v_row.mc_username,
    'mcUuid', COALESCE(v_row.mc_uuid, ''),
    'method', v_row.method
  );
END;
$$;

-- Atomic single-use website challenge consumption RPC (race-safe)
CREATE OR REPLACE FUNCTION public.consume_auth_challenge(p_code text, p_poll_token_hash text)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_row public.auth_challenges%ROWTYPE;
BEGIN
  SELECT * INTO v_row FROM public.auth_challenges WHERE code = upper(trim(p_code)) FOR UPDATE;
  IF NOT FOUND THEN
    RETURN jsonb_build_object('ok', false, 'code', 'NOT_FOUND');
  END IF;
  IF v_row.poll_token_hash <> p_poll_token_hash THEN
    RETURN jsonb_build_object('ok', false, 'code', 'UNAUTHORIZED');
  END IF;
  IF v_row.expires_at <= now() AND v_row.state NOT IN ('SUCCESS') THEN
    UPDATE public.auth_challenges SET state = 'EXPIRED', updated_at = now() WHERE id = v_row.id;
    RETURN jsonb_build_object('ok', false, 'code', 'EXPIRED', 'state', 'EXPIRED');
  END IF;
  IF v_row.consumed_at IS NOT NULL THEN
    RETURN jsonb_build_object('ok', false, 'code', 'ALREADY_CONSUMED', 'state', v_row.state);
  END IF;
  IF v_row.state <> 'SUCCESS' THEN
    RETURN jsonb_build_object(
      'ok', true,
      'ready', false,
      'state', v_row.state,
      'expiresAt', v_row.expires_at
    );
  END IF;

  UPDATE public.auth_challenges SET consumed_at = now(), updated_at = now() WHERE id = v_row.id;
  RETURN jsonb_build_object(
    'ok', true,
    'ready', true,
    'state', 'SUCCESS',
    'accountId', v_row.verified_account_id,
    'sessionId', v_row.verified_session_id,
    'connectionId', v_row.connection_id,
    'ticket', v_row.issued_ticket_json
  );
END;
$$;

REVOKE ALL ON FUNCTION public.consume_auth_credential(text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.consume_auth_credential(text) TO service_role;

REVOKE ALL ON FUNCTION public.consume_auth_challenge(text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.consume_auth_challenge(text, text) TO service_role;

-- Backfill existing public.users into public.auth_accounts cleanly (idempotent)
INSERT INTO public.auth_accounts (id, role, status)
SELECT id, 'user', 'active' FROM public.users
ON CONFLICT (id) DO NOTHING;
