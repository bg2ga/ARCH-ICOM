// Package main implements a private tsnet node for the Android radio transport.
package main

import (
	"context"
	"encoding/json"
	"io"
	"log"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"

	"tailscale.com/ipn"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/tsnet"
	"tailscale.com/types/logger"
)

func main() {}

type report struct {
	State   string
	Address string
	Login   string
}

type node struct {
	mu      sync.Mutex
	server  *tsnet.Server
	next    int64
	sockets map[int64]*socket
}
type socket struct {
	net.PacketConn
	peer netip.Addr
}

// Only allow an exact peer address/name or an explicitly advertised subnet.
// Never delegate resolution or packet delivery to the phone's LAN.
func destination(st *ipnstate.Status, name string) (netip.Addr, string) {
	name = strings.TrimSuffix(strings.ToLower(strings.TrimSpace(name)), ".")
	ip, err := netip.ParseAddr(name)
	if err == nil && (!ip.Is4() || ip.IsLoopback() || ip.IsUnspecified() || ip.IsMulticast() || ip.IsLinkLocalUnicast()) {
		return netip.Addr{}, "InvalidAddress"
	}
	var match netip.Addr
	routed := false
	for _, peer := range st.Peer {
		if peer == nil {
			continue
		}
		if ip.IsValid() {
			if slices.Contains(peer.TailscaleIPs, ip) {
				return ip, "Ready"
			}
			if peer.PrimaryRoutes != nil {
				for _, prefix := range peer.PrimaryRoutes.All() {
					if prefix.Bits() > 0 && prefix.Contains(ip) {
						routed = true
					}
				}
			}
			continue
		}
		dns := strings.ToLower(strings.TrimSuffix(peer.DNSName, "."))
		short, _, _ := strings.Cut(dns, ".")
		if name == "" || dns == "" || (name != short && name != dns) {
			continue
		}
		for _, addr := range peer.TailscaleIPs {
			if !addr.Is4() {
				continue
			}
			if match.IsValid() && match != addr {
				return netip.Addr{}, "Ambiguous"
			}
			match = addr
		}
	}
	if routed {
		return ip, "Ready"
	}
	if match.IsValid() {
		return match, "Ready"
	}
	if !ip.IsValid() {
		return netip.Addr{}, "UnknownPeer"
	}
	return netip.Addr{}, "NoRoute"
}

func (n *node) closeLocked() {
	for key, s := range n.sockets {
		delete(n.sockets, key)
		s.Close()
	}
	if n.server != nil {
		n.server.Close()
		n.server = nil
	}
}

// A node lives only in the app process. Its identity survives network changes
// and restarts under Context.noBackupFilesDir, outside exported preferences.
func (n *node) command(dir, action, name string) string {
	n.mu.Lock()
	defer n.mu.Unlock()
	r := n.run(dir, action, name)
	b, _ := json.Marshal(r)
	return string(b)
}

func (n *node) run(dir, action, name string) report {
	state := func(s string) report { return report{State: s} }
	if action == "stop" {
		n.closeLocked()
		return state("Off")
	}
	if n.server == nil {
		if action == "network" {
			return state("Off")
		}
		if !filepath.IsAbs(dir) || os.MkdirAll(dir, 0700) != nil {
			return state("StorageError")
		}
		log.SetOutput(io.Discard)
		srv := &tsnet.Server{Dir: dir, Hostname: "arch-icom", UserLogf: logger.Discard, Logf: logger.Discard}
		if err := srv.Start(); err != nil {
			return state("StartError")
		}
		n.server = srv
		n.sockets = make(map[int64]*socket)
	}
	if action == "network" {
		n.server.Sys().NetMon.Get().InjectEvent()
		return state("Changed")
	}
	lc, err := n.server.LocalClient()
	if err != nil {
		return state("StartError")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if action == "logout" {
		if err := lc.Logout(ctx); err != nil {
			return state("LogoutError")
		}
		n.closeLocked()
		return state("Off")
	}
	if action == "login" {
		if err := lc.StartLoginInteractive(ctx); err != nil {
			return state("LoginError")
		}
	}
	st, err := lc.StatusWithoutPeers(ctx)
	if err != nil {
		return state("StatusError")
	}
	if st.BackendState != "Running" {
		return report{State: st.BackendState, Login: st.AuthURL}
	}
	// tsnet uses a userspace router. These prefs apply to this node only.
	prefs, err := lc.GetPrefs(ctx)
	if err != nil {
		return state("StatusError")
	}
	if !prefs.RouteAll {
		if _, err = lc.EditPrefs(ctx, &ipn.MaskedPrefs{Prefs: ipn.Prefs{RouteAll: true}, RouteAllSet: true}); err != nil {
			return state("RouteError")
		}
	}
	ip, _ := n.server.TailscaleIPs()
	if !ip.IsValid() {
		return state("Starting")
	}
	if action != "resolve" {
		return report{State: "Running", Address: ip.String()}
	}
	full, err := lc.Status(ctx)
	if err != nil || full.BackendState != "Running" {
		return state("Starting")
	}
	dst, why := destination(full, name)
	if !dst.IsValid() {
		return state(why)
	}
	return report{State: "Ready", Address: dst.String()}
}

// ListenPacket returns a gVisor socket even for subnet destinations; Dial
// can select a host socket when an advertised route temporarily disappears.
func (n *node) open(host string, port int) int64 {
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.server == nil || port > 65535 {
		return 0
	}
	peer, err := netip.ParseAddr(host)
	if err != nil || !peer.Is4() {
		return 0
	}
	local, _ := n.server.TailscaleIPs()
	if !local.IsValid() {
		return 0
	}
	pc, err := n.server.ListenPacket("udp4", netip.AddrPortFrom(local, uint16(max(port, 0))).String())
	if err != nil {
		return 0
	}
	addr, err := netip.ParseAddrPort(pc.LocalAddr().String())
	if err != nil || addr.Port() == 0 {
		pc.Close()
		return 0
	}
	n.next++
	handle := (n.next << 16) | int64(addr.Port())
	n.sockets[handle] = &socket{pc, peer}
	return handle
}
func (n *node) lookup(id int64, remove bool) *socket {
	n.mu.Lock()
	s := n.sockets[id]
	if remove {
		delete(n.sockets, id)
	}
	n.mu.Unlock()
	return s
}
func (n *node) closeSocket(id int64) {
	if s := n.lookup(id, true); s != nil {
		s.Close()
	}
}
func (n *node) write(id int64, port int, b []byte) int {
	s := n.lookup(id, false)
	if s == nil || port < 1 || port > 65535 {
		return -1
	}
	addr := netip.AddrPortFrom(s.peer, uint16(port))
	if sent, err := s.WriteTo(b, net.UDPAddrFromAddrPort(addr)); err == nil {
		return sent
	}
	return -1
}
func (n *node) read(id int64, b []byte) int64 {
	s := n.lookup(id, false)
	if s == nil {
		return -1
	}
	for {
		count, from, err := s.ReadFrom(b)
		if err != nil {
			return -1
		}
		src, ok := from.(*net.UDPAddr)
		if ok && src.AddrPort().Addr().Unmap() == s.peer {
			return int64(src.Port)<<16 | int64(count)
		}
	}
}
