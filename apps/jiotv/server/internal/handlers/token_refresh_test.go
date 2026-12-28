package handlers

import (
	"encoding/base64"
	"fmt"
	"strconv"
	"testing"
	"time"
)

func testJWT(exp time.Time) string {
	body := base64.RawURLEncoding.EncodeToString([]byte(fmt.Sprintf(`{"exp":%d}`, exp.Unix())))
	return "h." + body + ".s"
}

func TestTokenRefreshTiming(t *testing.T) {
	now := time.Unix(1_800_000_000, 0)
	ago := func(d time.Duration) string { return strconv.FormatInt(now.Add(-d).Unix(), 10) }
	for _, tt := range []struct {
		name, token, last string
		want              bool
	}{
		{"jwt with an hour left", testJWT(now.Add(time.Hour)), "", false},
		{"jwt with five minutes left", testJWT(now.Add(5 * time.Minute)), ago(0), true},
		{"jwt already expired", testJWT(now.Add(-time.Minute)), ago(0), true},
		{"opaque, renewed an hour ago", "opaque", ago(time.Hour), false},
		{"opaque, renewed 1h55 ago", "opaque", ago(115 * time.Minute), true},
		{"opaque, age unknown", "opaque", "", true},
	} {
		got := shouldRefreshToken(tt.token, tt.last, jwtTokenRefreshLeadTime, accessTokenFallbackTTL, accessTokenFallbackLeadTime, now)
		if got != tt.want {
			t.Errorf("%s: got %v, want %v", tt.name, got, tt.want)
		}
		next, ok := nextTokenValidationCheck(tt.token, tt.last, jwtTokenRefreshLeadTime, accessTokenFallbackTTL, accessTokenFallbackLeadTime, now)
		if !ok || next.Before(now.Add(credentialRefreshRetryBackoff)) {
			t.Errorf("%s: next check %v is too soon", tt.name, next)
		}
	}
	if _, ok := nextTokenValidationCheck("", "", 0, 0, 0, now); ok {
		t.Error("no token should need no check")
	}
}
