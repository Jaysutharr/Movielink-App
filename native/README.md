# Programs bundled in the app (app/src/main/jniLibs/arm64-v8a)

libmlserver.so (source: native/server):
    cd native/server
    GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w" -o libmlserver.so .

libcloudflared.so (Cloudflare's official source, tag 2026.9.3, plus one DNS file for Android):
    git clone -b 2026.9.3 https://github.com/cloudflare/cloudflared
    cp cloudflared/movielink_android_dns.go cloudflared/cmd/cloudflared/
    cd cloudflared
    GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -X main.Version=2026.9.3" -o libcloudflared.so ./cmd/cloudflared
(native/cloudflared/mirrors.sh is only needed where the normal Go package server is blocked.)

cloudflared is Apache-2.0 licensed; include its license when you distribute the app.
