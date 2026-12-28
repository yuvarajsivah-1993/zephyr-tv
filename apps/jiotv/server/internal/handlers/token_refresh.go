package handlers

import (
	"encoding/base64"
	"encoding/json"
	"strconv"
	"strings"
	"time"
)

// This file is missing from the public source archive; it is rebuilt here from how auth.go and
// drm.go call it. Tokens are renewed a little before they run out: Jio's own expiry is used when
// the token carries one (a JWT "exp"), otherwise the time of the last renewal plus a safe lifetime.
const (
	jwtTokenRefreshLeadTime       = 10 * time.Minute
	accessTokenFallbackTTL        = 2 * time.Hour
	accessTokenFallbackLeadTime   = 10 * time.Minute
	ssoTokenFallbackTTL           = 24 * time.Hour
	ssoTokenFallbackLeadTime      = time.Hour
	credentialRefreshRetryBackoff = 30 * time.Second
	// minCredentialValidationInterval is the least time between two checks after a renewal.
	minCredentialValidationInterval = 30 * time.Second
)

// jwtExpiry reads the expiry of a JWT without verifying it; Jio does the verifying.
func jwtExpiry(token string) (time.Time, bool) {
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		return time.Time{}, false
	}
	payload, err := base64.RawURLEncoding.DecodeString(strings.TrimRight(parts[1], "="))
	if err != nil {
		return time.Time{}, false
	}
	var claims struct {
		Exp float64 `json:"exp"`
	}
	if json.Unmarshal(payload, &claims) != nil || claims.Exp <= 0 {
		return time.Time{}, false
	}
	return time.Unix(int64(claims.Exp), 0), true
}

// tokenRefreshDueAt returns when a token should be renewed, and false when nothing tells us.
func tokenRefreshDueAt(token, lastRefresh string, jwtLead, fallbackTTL, fallbackLead time.Duration) (time.Time, bool) {
	if expiry, ok := jwtExpiry(token); ok {
		return expiry.Add(-jwtLead), true
	}
	seconds, err := strconv.ParseInt(strings.TrimSpace(lastRefresh), 10, 64)
	if err != nil || seconds <= 0 {
		return time.Time{}, false
	}
	return time.Unix(seconds, 0).Add(fallbackTTL - fallbackLead), true
}

// shouldRefreshToken reports whether a token has to be renewed now. An unknown age counts as old.
func shouldRefreshToken(token, lastRefresh string, jwtLead, fallbackTTL, fallbackLead time.Duration, now time.Time) bool {
	due, ok := tokenRefreshDueAt(token, lastRefresh, jwtLead, fallbackTTL, fallbackLead)
	return !ok || !now.Before(due)
}

// nextTokenValidationCheck returns when to look at a token again; false when there is no token.
// It never answers a time in the past, so a short-lived token cannot cause a renewal on every request.
func nextTokenValidationCheck(token, lastRefresh string, jwtLead, fallbackTTL, fallbackLead time.Duration, now time.Time) (time.Time, bool) {
	if token == "" {
		return time.Time{}, false
	}
	soonest := now.Add(credentialRefreshRetryBackoff)
	due, ok := tokenRefreshDueAt(token, lastRefresh, jwtLead, fallbackTTL, fallbackLead)
	if !ok || due.Before(soonest) {
		return soonest, true
	}
	return due, true
}
