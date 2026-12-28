package main

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"strings"
	"sync"
	"time"
)

const (
	RoleHost         = "host"
	RoleGuest        = "guest"
	MinSecretBytes   = 32
	MaxTokenLength   = 2048
	MaxTokenLifetime = 10 * time.Minute
	DefaultMaxJTIs   = 50_000
)

var (
	ErrTokenMalformed       = errors.New("malformed session token")
	ErrTokenSignature       = errors.New("invalid token signature")
	ErrTokenExpired         = errors.New("session token expired")
	ErrTokenReplayed        = errors.New("session token already used")
	ErrTokenRole            = errors.New("invalid token role")
	ErrTokenTTLTooBig       = errors.New("token lifetime exceeds maximum")
	ErrTokenReplayStoreFull = errors.New("replay protection store capacity reached")
)

// TokenClaims represents a short-lived, single-purpose relay authorization token
// signed by the Abyss Portal backend (never by clients).
type TokenClaims struct {
	JTI            string `json:"jti"`
	SessionID      string `json:"sid"`
	Role           string `json:"role"`
	UID            string `json:"uid"`
	MaxConnections int    `json:"maxConn,omitempty"`
	MaxBytesPerMin int64  `json:"maxBytesPerMin,omitempty"`
	ExpiresAt      int64  `json:"exp"`
}

type TokenVerifier struct {
	secret  []byte
	maxUsed int
	mu      sync.Mutex
	used    map[string]int64 // jti -> expiry unix seconds
}

func NewTokenVerifier(secret []byte) (*TokenVerifier, error) {
	if len(secret) < MinSecretBytes {
		return nil, errors.New("relay signing secret must be at least 32 bytes")
	}
	cp := make([]byte, len(secret))
	copy(cp, secret)
	return &TokenVerifier{
		secret:  cp,
		maxUsed: DefaultMaxJTIs,
		used:    make(map[string]int64),
	}, nil
}

// SignToken signs claims into "<base64url(json)>.<base64url(hmac)>".
// Used by the Portal backend and automated tests.
func SignToken(secret []byte, claims TokenClaims) (string, error) {
	if len(secret) < MinSecretBytes {
		return "", errors.New("signing secret too short")
	}
	raw, err := json.Marshal(claims)
	if err != nil {
		return "", err
	}
	payload := base64.RawURLEncoding.EncodeToString(raw)
	mac := hmac.New(sha256.New, secret)
	mac.Write([]byte(payload))
	sig := base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
	return payload + "." + sig, nil
}

func (v *TokenVerifier) VerifyAndConsume(token, expectedRole string, now time.Time) (TokenClaims, error) {
	var zero TokenClaims
	if len(token) == 0 || len(token) > MaxTokenLength {
		return zero, ErrTokenMalformed
	}
	dot := strings.IndexByte(token, '.')
	if dot <= 0 || dot >= len(token)-1 || strings.IndexByte(token[dot+1:], '.') != -1 {
		return zero, ErrTokenMalformed
	}
	payload := token[:dot]
	sigEncoded := token[dot+1:]

	gotSig, err := base64.RawURLEncoding.DecodeString(sigEncoded)
	if err != nil {
		return zero, ErrTokenMalformed
	}
	mac := hmac.New(sha256.New, v.secret)
	mac.Write([]byte(payload))
	wantSig := mac.Sum(nil)
	if !hmac.Equal(gotSig, wantSig) {
		return zero, ErrTokenSignature
	}

	raw, err := base64.RawURLEncoding.DecodeString(payload)
	if err != nil {
		return zero, ErrTokenMalformed
	}
	var claims TokenClaims
	if err := json.Unmarshal(raw, &claims); err != nil {
		return zero, ErrTokenMalformed
	}
	if claims.JTI == "" || claims.SessionID == "" || claims.UID == "" {
		return zero, ErrTokenMalformed
	}
	if claims.Role != expectedRole {
		return zero, ErrTokenRole
	}
	nowUnix := now.Unix()
	if claims.ExpiresAt <= nowUnix {
		return zero, ErrTokenExpired
	}
	if claims.ExpiresAt-nowUnix > int64(MaxTokenLifetime.Seconds()) {
		return zero, ErrTokenTTLTooBig
	}

	// Single-use JTI replay protection
	v.mu.Lock()
	defer v.mu.Unlock()
	for jti, exp := range v.used {
		if exp <= nowUnix {
			delete(v.used, jti)
		}
	}
	if _, exists := v.used[claims.JTI]; exists {
		return zero, ErrTokenReplayed
	}
	if v.maxUsed > 0 && len(v.used) >= v.maxUsed {
		return zero, ErrTokenReplayStoreFull
	}
	v.used[claims.JTI] = claims.ExpiresAt
	return claims, nil
}
