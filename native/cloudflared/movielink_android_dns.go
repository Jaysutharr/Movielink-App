//go:build android

package main

import (
	"context"
	"net"
	"time"
)

// Added for MovieLink: a pure-Go Android build has no /etc/resolv.conf, so ask public DNS servers.
func init() {
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			d := net.Dialer{Timeout: 3 * time.Second}
			conn, err := d.DialContext(ctx, network, "1.1.1.1:53")
			if err != nil {
				return d.DialContext(ctx, network, "8.8.8.8:53")
			}
			return conn, nil
		},
	}
}
