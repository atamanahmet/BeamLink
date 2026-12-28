// Command beamlink-pi is a small receive only BeamLink peer.
package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/adapters/disk"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/adapters/mdns"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/adapters/nexus"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/app"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/server"
)

const usage = `usage:
  beamlink-pi join [-name NAME] [-port PORT] [-music DIR] [-animations DIR] <nexus host:port> <fingerprint>
  beamlink-pi serve [-allow EXT,EXT] [-allow-all]`

const diskReserve = 500 << 20

func main() {
	log.SetFlags(0)
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	err := run(ctx, os.Args[1:])
	stop()
	if err != nil && !errors.Is(err, context.Canceled) {
		log.Fatal(err)
	}
}

func run(ctx context.Context, args []string) error {
	if len(args) == 0 {
		return errors.New(usage)
	}
	base, err := os.UserConfigDir()
	if err != nil {
		return err
	}
	store := disk.Store{Dir: filepath.Join(base, "beamlink-pi")}
	switch args[0] {
	case "join":
		return join(ctx, store, args[1:])
	case "serve":
		return serve(ctx, store, args[1:])
	default:
		return errors.New(usage)
	}
}

func client(state domain.State, id disk.Identity) *nexus.Client {
	return &nexus.Client{
		Address:         state.Nexus,
		Pin:             state.Pin,
		Port:            state.Port,
		Key:             id.Key,
		CertFingerprint: nexus.Fingerprint(id.Cert.Certificate[0]),
	}
}

func join(ctx context.Context, store disk.Store, args []string) error {
	host, err := os.Hostname()
	if err != nil {
		return err
	}
	home, err := os.UserHomeDir()
	if err != nil {
		return err
	}
	flags := flag.NewFlagSet("join", flag.ContinueOnError)
	name := flags.String("name", host, "name shown in BeamLink")
	port := flags.Int("port", 9091, "receive port")
	music := flags.String("music", filepath.Join(home, "Music"), "music folder")
	animations := flags.String("animations", filepath.Join(home, "Animations"), "animation folder")
	if err := flags.Parse(args); err != nil {
		return err
	}
	if flags.NArg() != 2 {
		return errors.New(usage)
	}
	pin, err := domain.CanonicalPin(flags.Arg(1))
	if err != nil {
		return err
	}
	id, err := store.Identity()
	if err != nil {
		return err
	}
	state := domain.State{
		Nexus:      strings.TrimSuffix(strings.TrimPrefix(flags.Arg(0), "https://"), "/"),
		Pin:        pin,
		Port:       *port,
		Music:      *music,
		Animations: *animations,
	}
	state.Tokens, err = app.Join(ctx, client(state, id), *name, app.Sleep)
	if err != nil {
		return fmt.Errorf("join: %w", err)
	}
	log.Printf("approved as %q", state.Tokens.ApprovedName)
	return store.Save(state)
}

func serve(ctx context.Context, store disk.Store, args []string) error {
	flags := flag.NewFlagSet("serve", flag.ContinueOnError)
	allow := flags.String("allow", "", "more extensions to accept, comma separated")
	allowAll := flags.Bool("allow-all", false, "accept every file type")
	if err := flags.Parse(args); err != nil {
		return err
	}
	if flags.NArg() != 0 {
		return errors.New(usage)
	}
	state, err := store.Load()
	if errors.Is(err, os.ErrNotExist) {
		return errors.New("not joined, run join first")
	}
	if err != nil {
		return err
	}
	id, err := store.Identity()
	if err != nil {
		return err
	}
	account := app.NewAccount(state, store)
	peer := client(state, id)
	peer.Account = account
	staging := disk.Staging{Music: state.Music, Animations: state.Animations}
	receiver := app.NewReceiver(staging, peer, diskReserve, time.Now)
	if err := receiver.Recover(); err != nil {
		return fmt.Errorf("recover: %w", err)
	}

	wake := make(chan struct{}, 1)
	signalWake := func() {
		select {
		case wake <- struct{}{}:
		default:
		}
	}
	ctx, cancel := context.WithCancel(ctx)
	var group sync.WaitGroup
	start := func(work func()) {
		group.Add(1)
		go func() {
			defer group.Done()
			work()
		}()
	}
	start(func() { receiver.Run(ctx) })
	start(func() { app.NewPresence(peer, account, wake).Run(ctx) })
	start(func() {
		if err := mdns.Listen(ctx, signalWake); err != nil {
			log.Printf("mdns wake off: %v", err)
		}
	})
	handler := (&server.Server{
		Receiver: receiver,
		Account:  account,
		Senders:  peer,
		Filter:   domain.NewFilter(*allow, *allowAll),
	}).Handler()
	err = server.Serve(ctx, state.Port, id.Cert, handler, signalWake)
	cancel()
	group.Wait()
	return err
}
