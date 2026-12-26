// MovieLink built-in server: runs inside the Android app, streams the movie the app reads,
// and publishes itself through a Cloudflare quick tunnel.
package main

import (
	"bufio"
	"crypto/rand"
	"crypto/subtle"
	_ "embed"
	"encoding/base64"
	"encoding/json"
	"flag"
	"fmt"
	"html"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/gorilla/websocket"
)

//go:embed player.html
var playerHTML string

const (
	chunkSize   = 64 * 1024
	windowBytes = 2 * 1024 * 1024
	hostGrace   = 60 * time.Second
)

type frame struct {
	kind byte
	data []byte
}

type host struct {
	conn *websocket.Conn
	mu   sync.Mutex
}

func (h *host) send(v any) error {
	h.mu.Lock()
	defer h.mu.Unlock()
	h.conn.SetWriteDeadline(time.Now().Add(10 * time.Second))
	return h.conn.WriteJSON(v)
}

type session struct {
	token, secret, filename, mime, resolution string
	size, duration                            int64
	host                                      *host // nil while the app reconnects
	streams                                   map[string]*stream
}

type stream struct {
	frames chan frame
	stop   chan struct{}
	once   sync.Once
}

func (s *stream) close() { s.once.Do(func() { close(s.stop) }) }

var (
	mu      sync.Mutex
	current *session // one phone shares one movie at a time
	tun     *tunnel
)

func randomText(n int) string {
	b := make([]byte, n)
	if _, err := rand.Read(b); err != nil {
		panic(err)
	}
	return base64.RawURLEncoding.EncodeToString(b)
}

// ---- Cloudflare tunnel ----

var urlPattern = regexp.MustCompile(`https://[a-z0-9]+(-[a-z0-9]+)+\.trycloudflare\.com`)

type tunnel struct {
	cmd   *exec.Cmd
	url   string
	ready chan struct{} // closed once url is usable or the process has failed
	once  sync.Once
}

var (
	cloudflaredPath = flag.String("cloudflared", "cloudflared", "path to the cloudflared binary")
	homeDir         = flag.String("home", os.TempDir(), "writable directory")
	listenAddr      = flag.String("listen", "127.0.0.1:18080", "listen address")
)

func startTunnel() *tunnel {
	t := &tunnel{ready: make(chan struct{})}
	t.cmd = exec.Command(*cloudflaredPath, "tunnel", "--no-autoupdate", "--url", "http://"+*listenAddr)
	t.cmd.Env = append(os.Environ(), "HOME="+*homeDir)
	t.cmd.Dir = *homeDir
	t.cmd.SysProcAttr = &syscall.SysProcAttr{Pdeathsig: syscall.SIGKILL}
	out, w := io.Pipe()
	t.cmd.Stdout, t.cmd.Stderr = w, w
	finish := func() { t.once.Do(func() { close(t.ready) }) }
	go func() {
		scanner := bufio.NewScanner(out)
		scanner.Buffer(make([]byte, 64*1024), 1024*1024)
		found := ""
		for scanner.Scan() {
			line := scanner.Text()
			log.Print("cloudflared: ", line)
			if m := urlPattern.FindString(line); m != "" && found == "" {
				found = m
				// If the "connected" line never shows up, use the address anyway.
				time.AfterFunc(15*time.Second, func() { t.once.Do(func() { t.url = m; close(t.ready) }) })
			}
			if found != "" && strings.Contains(line, "Registered tunnel connection") {
				t.once.Do(func() { t.url = found; close(t.ready) })
			}
		}
		io.Copy(io.Discard, out)
	}()
	if err := t.cmd.Start(); err != nil {
		log.Print("cloudflared did not start: ", err)
		w.Close()
		finish()
		return t
	}
	go func() {
		err := t.cmd.Wait()
		log.Print("cloudflared exited: ", err)
		w.Close()
		finish()
		mu.Lock()
		defer mu.Unlock()
		if tun == t { // died by itself: the public link no longer works
			tun = nil
			if current != nil && current.host != nil {
				h := current.host
				go h.send(map[string]any{"type": "error", "code": "SESSION_EXPIRED",
					"message": "The internet tunnel closed. Tap Start Server for a new link."})
			}
			endSessionLocked()
		}
	}()
	return t
}

func stopTunnelLocked() {
	if tun != nil {
		if tun.cmd.Process != nil {
			tun.cmd.Process.Kill()
		}
		tun = nil
	}
}

func endSessionLocked() {
	if current == nil {
		return
	}
	for _, s := range current.streams {
		s.close()
	}
	current = nil
}

// ---- connection from the app (same phone only) ----

func fromThisPhone(r *http.Request) bool {
	ip, _, _ := net.SplitHostPort(r.RemoteAddr)
	// cloudflared also connects from 127.0.0.1, so refuse anything it forwarded.
	return net.ParseIP(ip).IsLoopback() && r.Header.Get("Cf-Connecting-Ip") == "" &&
		r.Header.Get("X-Forwarded-For") == "" && r.Header.Get("Origin") == ""
}

type message struct {
	Type         string  `json:"type"`
	Filename     string  `json:"filename"`
	MimeType     string  `json:"mimeType"`
	Resolution   string  `json:"resolution"`
	Size         int64   `json:"fileSizeBytes"`
	Duration     float64 `json:"durationSeconds"`
	SessionToken string  `json:"sessionToken"`
	HostSecret   string  `json:"hostSecret"`
}

var upgrader = websocket.Upgrader{}

func hostSocket(w http.ResponseWriter, r *http.Request) {
	if !fromThisPhone(r) {
		http.Error(w, "Forbidden", http.StatusForbidden)
		return
	}
	conn, err := upgrader.Upgrade(w, r, nil)
	if err != nil {
		return
	}
	conn.SetReadLimit(1024 * 1024)
	h := &host{conn: conn}
	defer func() {
		conn.Close()
		hostGone(h)
	}()
	for {
		kind, data, err := conn.ReadMessage()
		if err != nil {
			return
		}
		if kind == websocket.BinaryMessage {
			deliver(h, data)
			continue
		}
		var m message
		if json.Unmarshal(data, &m) != nil {
			continue
		}
		switch m.Type {
		case "register_session":
			register(h, m)
		case "reconnect_session":
			reconnect(h, m)
		case "stop_session":
			mu.Lock()
			if current != nil && current.token == m.SessionToken {
				endSessionLocked()
				stopTunnelLocked()
			}
			mu.Unlock()
		case "ping":
			h.send(map[string]any{"type": "pong", "ts": time.Now().UnixMilli()})
		}
	}
}

func register(h *host, m message) {
	if m.Size <= 0 || m.Filename == "" {
		h.send(map[string]any{"type": "error", "code": "INVALID_MEDIA", "message": "This movie file could not be read."})
		return
	}
	mu.Lock()
	endSessionLocked()
	s := &session{
		token: randomText(18), secret: randomText(24), filename: m.Filename, mime: m.MimeType,
		resolution: m.Resolution, size: m.Size, duration: int64(m.Duration), host: h,
		streams: map[string]*stream{},
	}
	current = s
	if tun == nil {
		tun = startTunnel()
	}
	t := tun
	mu.Unlock()
	go announce(s, h, t)
}

// announce waits for the public address before telling the app that the server is live.
func announce(s *session, h *host, t *tunnel) {
	select {
	case <-t.ready:
	case <-time.After(45 * time.Second):
	}
	ok := false
	select {
	case <-t.ready:
		ok = t.url != ""
	default:
	}
	mu.Lock()
	if current != s {
		mu.Unlock()
		return
	}
	if !ok {
		endSessionLocked()
		stopTunnelLocked()
		mu.Unlock()
		h.send(map[string]any{"type": "error", "code": "TUNNEL_FAILED",
			"message": "Could not create the internet link. Check your internet connection and try again."})
		return
	}
	mu.Unlock()
	sendRegistered(h, s, t.url)
}

func sendRegistered(h *host, s *session, base string) {
	h.send(map[string]any{
		"type": "session_registered", "sessionToken": s.token, "hostSecret": s.secret,
		"publicUrl": base + "/s/" + s.token, "watchUrl": base + "/s/" + s.token,
		"streamUrl": base + "/stream/" + s.token, "chunkSizeBytes": chunkSize, "windowBytes": windowBytes,
	})
}

func reconnect(h *host, m message) {
	mu.Lock()
	s, t := current, tun
	if s == nil || t == nil || s.token != m.SessionToken ||
		subtle.ConstantTimeCompare([]byte(s.secret), []byte(m.HostSecret)) != 1 {
		mu.Unlock()
		h.send(map[string]any{"type": "error", "code": "SESSION_EXPIRED", "message": "Start the server again for a new link."})
		return
	}
	s.host = h
	mu.Unlock()
	go announce(s, h, t)
}

func hostGone(h *host) {
	mu.Lock()
	defer mu.Unlock()
	s := current
	if s == nil || s.host != h {
		return
	}
	s.host = nil
	for _, st := range s.streams {
		st.close()
	}
	time.AfterFunc(hostGrace, func() {
		mu.Lock()
		defer mu.Unlock()
		if current == s && s.host == nil {
			endSessionLocked()
			stopTunnelLocked()
		}
	})
}

// deliver routes one binary frame: 1 byte type, 36 bytes request id, payload.
func deliver(h *host, data []byte) {
	if len(data) < 37 {
		return
	}
	id := strings.TrimSpace(string(data[1:37]))
	mu.Lock()
	var st *stream
	if current != nil && current.host == h {
		st = current.streams[id]
	}
	mu.Unlock()
	if st == nil {
		return
	}
	// The credit window keeps far fewer chunks in flight than the channel holds.
	select {
	case st.frames <- frame{data[0], data[37:]}:
	case <-st.stop:
	}
}

// ---- viewers ----

func lookup(token string) (s *session, status string) {
	mu.Lock()
	defer mu.Unlock()
	if current == nil || current.token != token {
		return nil, "expired"
	}
	if current.host == nil {
		return current, "reconnecting"
	}
	return current, "live"
}

func secureHeaders(w http.ResponseWriter, contentType string) {
	w.Header().Set("Content-Type", contentType)
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Referrer-Policy", "no-referrer")
	w.Header().Set("X-Content-Type-Options", "nosniff")
}

func writeJSON(w http.ResponseWriter, v any) {
	secureHeaders(w, "application/json; charset=utf-8")
	json.NewEncoder(w).Encode(v)
}

func player(w http.ResponseWriter, r *http.Request) {
	token := strings.TrimPrefix(strings.TrimPrefix(r.URL.Path, "/s/"), "/watch/")
	s, status := lookup(token)
	name, res, dur := "MovieLink Stream", "HD", int64(0)
	if s != nil {
		name, res, dur = s.filename, s.resolution, s.duration
	}
	initial, _ := json.Marshal(map[string]any{"token": token, "status": status, "filename": name,
		"resolution": res, "durationSeconds": dur}) // Marshal escapes <, > and &
	secureHeaders(w, "text/html; charset=utf-8")
	w.Header().Set("Content-Security-Policy", "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; media-src 'self' blob:; connect-src 'self'; img-src 'self' data:; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
	switch status {
	case "expired":
		w.WriteHeader(http.StatusGone)
	case "reconnecting":
		w.WriteHeader(http.StatusServiceUnavailable)
	}
	io.WriteString(w, strings.NewReplacer("__FILENAME__", html.EscapeString(name), "__INITIAL__", string(initial)).Replace(playerHTML))
}

func api(w http.ResponseWriter, r *http.Request) {
	parts := strings.Split(strings.TrimPrefix(r.URL.Path, "/api/session/"), "/")
	if len(parts) != 2 {
		http.NotFound(w, r)
		return
	}
	s, status := lookup(parts[0])
	switch parts[1] {
	case "status":
		out := map[string]any{"status": status, "filename": nil, "resolution": nil, "durationSeconds": 0}
		if s != nil {
			out["filename"], out["resolution"], out["durationSeconds"] = s.filename, s.resolution, s.duration
		}
		writeJSON(w, out)
	case "media":
		if s == nil {
			http.NotFound(w, r)
			return
		}
		// The phone does not convert video, so there is no quality menu and no audio conversion.
		writeJSON(w, map[string]any{"probed": true, "ffmpegAvailable": false, "needsAudioTranscode": false,
			"audioTracks": []any{}, "defaultAudioIndex": 0, "durationSeconds": s.duration, "video": nil})
	case "telemetry":
		w.WriteHeader(http.StatusNoContent)
	default:
		http.NotFound(w, r)
	}
}

var rangePattern = regexp.MustCompile(`^bytes=(\d*)-(\d*)`)

func parseRange(header string, size int64) (start, end int64, partial, ok bool) {
	m := rangePattern.FindStringSubmatch(header)
	if m == nil {
		return 0, size - 1, false, true
	}
	start, end = 0, size-1
	a, errA := strconv.ParseInt(m[1], 10, 64)
	b, errB := strconv.ParseInt(m[2], 10, 64)
	switch {
	case errA == nil:
		start = a
		if errB == nil && b < end {
			end = b
		}
	case errB == nil && b > 0: // last b bytes
		if b < size {
			start = size - b
		}
	default:
		return 0, 0, true, false
	}
	return start, end, true, start <= end && start < size
}

func streamMovie(w http.ResponseWriter, r *http.Request) {
	token := strings.TrimPrefix(r.URL.Path, "/stream/")
	s, status := lookup(token)
	if status == "expired" {
		http.Error(w, "Link Expired", http.StatusGone)
		return
	}
	if status != "live" {
		w.Header().Set("Retry-After", "2")
		http.Error(w, "Host Reconnecting", http.StatusServiceUnavailable)
		return
	}
	start, end, partial, ok := parseRange(r.Header.Get("Range"), s.size)
	if !ok {
		w.Header().Set("Content-Range", fmt.Sprintf("bytes */%d", s.size))
		w.WriteHeader(http.StatusRequestedRangeNotSatisfiable)
		return
	}
	mime := s.mime
	if !strings.HasPrefix(mime, "video/") {
		mime = "video/mp4"
	}
	secureHeaders(w, mime)
	w.Header().Set("Accept-Ranges", "bytes")
	w.Header().Set("Content-Length", strconv.FormatInt(end-start+1, 10))
	code := http.StatusOK
	if partial {
		code = http.StatusPartialContent
		w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", start, end, s.size))
	}
	if r.Method == http.MethodHead {
		w.WriteHeader(code)
		return
	}

	id := randomText(27) // 36 characters
	st := &stream{frames: make(chan frame, 2*windowBytes/chunkSize), stop: make(chan struct{})}
	mu.Lock()
	h := s.host
	if current != s || h == nil || len(s.streams) >= 12 {
		mu.Unlock()
		w.Header().Del("Content-Length")
		http.Error(w, "Busy, try again", http.StatusServiceUnavailable)
		return
	}
	s.streams[id] = st
	mu.Unlock()

	remaining := end - start + 1
	defer func() {
		st.close()
		mu.Lock()
		delete(s.streams, id)
		mu.Unlock()
		if remaining > 0 {
			h.send(map[string]any{"type": "cancel_request", "requestId": id})
		}
	}()
	if h.send(map[string]any{"type": "range_request", "requestId": id, "start": start, "end": end,
		"chunkSize": chunkSize, "windowBytes": windowBytes}) != nil {
		panic(http.ErrAbortHandler)
	}
	w.WriteHeader(code)
	consumed := 0
	for remaining > 0 {
		select {
		case f := <-st.frames:
			if f.kind != 1 { // ended early or the app reported an error
				panic(http.ErrAbortHandler)
			}
			if int64(len(f.data)) > remaining {
				f.data = f.data[:remaining]
			}
			if _, err := w.Write(f.data); err != nil {
				return
			}
			remaining -= int64(len(f.data))
			consumed += len(f.data)
			if consumed >= 2*chunkSize && remaining > 0 {
				h.send(map[string]any{"type": "credit_grant", "requestId": id, "bytes": consumed})
				consumed = 0
			}
		case <-r.Context().Done():
			return
		case <-st.stop:
			panic(http.ErrAbortHandler)
		case <-time.After(45 * time.Second):
			panic(http.ErrAbortHandler)
		}
	}
}

func main() {
	flag.Parse()
	// The app holds our stdin open; when the app process ends, so do we.
	go func() {
		io.Copy(io.Discard, os.Stdin)
		mu.Lock()
		stopTunnelLocked()
		os.Exit(0)
	}()
	routes := http.NewServeMux()
	routes.HandleFunc("/ws/host", hostSocket)
	routes.HandleFunc("/s/", player)
	routes.HandleFunc("/watch/", player)
	routes.HandleFunc("/api/session/", api)
	routes.HandleFunc("/stream/", streamMovie)
	routes.HandleFunc("/health", func(w http.ResponseWriter, _ *http.Request) { writeJSON(w, map[string]any{"ok": true}) })
	server := &http.Server{Addr: *listenAddr, Handler: routes, ReadHeaderTimeout: 30 * time.Second}
	log.Print("MovieLink server on ", *listenAddr)
	log.Fatal(server.ListenAndServe())
}
