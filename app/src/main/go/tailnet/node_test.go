package main

import (
	"context"
	"net/http/httptest"
	"net/netip"
	"testing"
	"time"

	"tailscale.com/ipn/ipnstate"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/key"
	"tailscale.com/types/logger"
	"tailscale.com/types/views"
)

func TestDestination(t *testing.T) {
	p := &ipnstate.PeerStatus{DNSName: "radio.example.ts.net.", TailscaleIPs: []netip.Addr{netip.MustParseAddr("100.68.2.5")}}
	st := new(ipnstate.Status)
	st.Peer = map[key.NodePublic]*ipnstate.PeerStatus{{}: p}
	routes := views.SliceOf([]netip.Prefix{netip.MustParsePrefix("192.0.2.0/24"), netip.MustParsePrefix("0.0.0.0/0")})
	p.PrimaryRoutes = &routes
	for name, want := range map[string]string{
		"radio":                "100.68.2.5",
		"Radio.example.ts.net": "100.68.2.5",
		"100.68.2.5":           "100.68.2.5",
		"192.0.2.53":           "192.0.2.53",
		"198.51.100.32":        "",
		"outside.example":      "",
		"127.0.0.1":            "",
		"::1":                  "",
	} {
		ip, why := destination(st, name)
		if (want == "" && ip.IsValid()) || (want != "" && (why != "Ready" || ip.String() != want)) {
			t.Errorf("%s = %v %s", name, ip, why)
		}
	}
	p.PrimaryRoutes = nil
	if _, why := destination(st, "192.0.2.53"); why != "NoRoute" {
		t.Fatal(why)
	}
}

// Run both peers and the coordination, STUN and DERP services on loopback.
func TestThreeUserSpaceSockets(t *testing.T) {
	t.Setenv("TS_AUTHKEY", "")
	derp := integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1")
	ctl := &testcontrol.Server{DERPMap: derp, MagicDNSDomain: "test.ts.net", Logf: logger.Discard}
	ctl.HTTPTestServer = httptest.NewServer(ctl)
	defer ctl.HTTPTestServer.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 40*time.Second)
	defer cancel()
	join := func(name string) *node {
		srv := &tsnet.Server{Dir: t.TempDir(), Hostname: name, ControlURL: ctl.HTTPTestServer.URL, UserLogf: logger.Discard, Logf: logger.Discard}
		if _, err := srv.Up(ctx); err != nil {
			t.Fatal(err)
		}
		return &node{server: srv, sockets: make(map[int64]*socket)}
	}
	a := join("arch")
	defer a.closeLocked()
	b := join("test")
	defer b.closeLocked()
	aip, _ := a.server.TailscaleIPs()
	bip, _ := b.server.TailscaleIPs()
	for a.run("", "resolve", bip.String()).State != "Ready" {
		if ctx.Err() != nil {
			t.Fatal("missing test peer")
		}
		time.Sleep(100 * time.Millisecond)
	}
	ids := make([]int64, 3)
	for i := range ids {
		ids[i] = a.open(bip.String(), -1)
		bid := b.open(aip.String(), 44060+i)
		if ids[i] == 0 || bid == 0 {
			t.Fatal("bind failed")
		}
		if a.open(bip.String(), int(ids[i]&65535)) != 0 {
			t.Fatal("duplicate port")
		}
		msg := []byte{0x62, byte(i), 0x00, 0xff}
		done := make(chan bool, 1)
		go func() {
			var buf [32]byte
			r := b.read(bid, buf[:])
			good := r>>16 == ids[i]&65535 && r&65535 == 4 && string(buf[:4]) == string(msg)
			done <- good && b.write(bid, int(r>>16), buf[:4]) == 4
		}()
		for {
			if a.write(ids[i], 44060+i, msg) != 4 {
				t.Fatal("send")
			}
			select {
			case ok := <-done:
				if !ok {
					t.Fatal("unexpected source or payload")
				}
			case <-time.After(200 * time.Millisecond):
				if ctx.Err() != nil {
					t.Fatal("local echo timeout")
				}
				continue
			}
			break
		}
		buf := make([]byte, 32)
		a.lookup(ids[i], false).SetReadDeadline(time.Now().Add(2 * time.Second))
		r := a.read(ids[i], buf)
		if r>>16 != int64(44060+i) || r&65535 != 4 || string(buf[:4]) != string(msg) {
			t.Fatal("return packet", r)
		}
	}
	closed := make(chan int64, 1)
	go func() { closed <- a.read(ids[1], make([]byte, 64)) }()
	time.Sleep(30 * time.Millisecond)
	a.closeSocket(ids[1])
	a.closeSocket(ids[1])
	select {
	case v := <-closed:
		if v != -1 {
			t.Fatal("read after close")
		}
	case <-time.After(time.Second):
		t.Fatal("read blocked on close")
	}
}
