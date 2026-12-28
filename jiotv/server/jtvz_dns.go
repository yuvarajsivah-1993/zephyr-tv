package main

import (
	"context"
	"net"
	"os"
	"runtime/debug"
	"strings"
	"time"
)

func init() {
	debug.SetGCPercent(50)
	debug.SetMemoryLimit(64 << 20)

	// Android CA certificates (Android 14+ uses apex conscrypt; older uses /system/etc/security/cacerts)
	if os.Getenv("SSL_CERT_DIR") == "" {
		var dirs []string
		for _, d := range []string{"/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts"} {
			if st, err := os.Stat(d); err == nil && st.IsDir() {
				dirs = append(dirs, d)
			}
		}
		if len(dirs) > 0 {
			_ = os.Setenv("SSL_CERT_DIR", strings.Join(dirs, ":"))
		}
	}

	// Android DNS resolver (uses JTVZ_DNS from MainActivity + public fallbacks)
	var servers []string
	if raw := strings.TrimSpace(os.Getenv("JTVZ_DNS")); raw != "" {
		for _, part := range strings.Split(raw, ",") {
			ip := strings.TrimSpace(part)
			if ip == "" {
				continue
			}
			if !strings.Contains(ip, ":") {
				ip += ":53"
			}
			servers = append(servers, ip)
		}
	}
	servers = append(servers, "8.8.8.8:53", "1.1.1.1:53", "8.8.4.4:53")

	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			d := net.Dialer{Timeout: 3 * time.Second}
			var lastErr error
			for _, s := range servers {
				conn, err := d.DialContext(ctx, "udp", s)
				if err == nil {
					return conn, nil
				}
				lastErr = err
			}
			return nil, lastErr
		},
	}
}
