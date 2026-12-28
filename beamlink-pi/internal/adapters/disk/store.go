// Package disk keeps the state, keys and transfer files on the SD card.
package disk

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/json"
	"encoding/pem"
	"errors"
	"math/big"
	"os"
	"path/filepath"
	"time"

	"github.com/atamanahmet/BeamLink/beamlink-pi/internal/domain"
)

// Store is the settings folder.
type Store struct {
	Dir string
}

// Identity is the device key and the TLS certificate of the receive port.
type Identity struct {
	Key  *ecdsa.PrivateKey
	Cert tls.Certificate
}

// Load reads the pairing state.
func (s Store) Load() (domain.State, error) {
	var state domain.State
	data, err := os.ReadFile(filepath.Join(s.Dir, "state.json"))
	if err != nil {
		return state, err
	}
	return state, json.Unmarshal(data, &state)
}

// Save replaces the pairing state.
func (s Store) Save(state domain.State) error {
	data, err := json.MarshalIndent(state, "", "  ")
	if err != nil {
		return err
	}
	return writeFile(filepath.Join(s.Dir, "state.json"), data)
}

// writeFile replaces a file in one step, readable by the owner only.
func writeFile(path string, data []byte) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	file, err := os.CreateTemp(filepath.Dir(path), "tmp-*")
	if err != nil {
		return err
	}
	_, err = file.Write(data)
	if err == nil {
		err = file.Sync()
	}
	err = errors.Join(err, file.Close())
	if err == nil {
		err = os.Rename(file.Name(), path)
	}
	if err != nil {
		return errors.Join(err, os.Remove(file.Name()))
	}
	return nil
}

// Identity loads the keys and certificate, creating them on first use.
func (s Store) Identity() (Identity, error) {
	device, err := s.key("device.key")
	if err != nil {
		return Identity{}, err
	}
	key, err := s.key("tls.key")
	if err != nil {
		return Identity{}, err
	}
	der, err := s.certificate(key)
	if err != nil {
		return Identity{}, err
	}
	return Identity{Key: device, Cert: tls.Certificate{Certificate: [][]byte{der}, PrivateKey: key}}, nil
}

func (s Store) key(name string) (*ecdsa.PrivateKey, error) {
	path := filepath.Join(s.Dir, name)
	data, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
		if err != nil {
			return nil, err
		}
		der, err := x509.MarshalECPrivateKey(key)
		if err != nil {
			return nil, err
		}
		return key, writeFile(path, pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: der}))
	}
	if err != nil {
		return nil, err
	}
	block, _ := pem.Decode(data)
	if block == nil {
		return nil, errors.New(name + " is not a PEM file")
	}
	return x509.ParseECPrivateKey(block.Bytes)
}

func (s Store) certificate(key *ecdsa.PrivateKey) ([]byte, error) {
	path := filepath.Join(s.Dir, "tls.der")
	der, err := os.ReadFile(path)
	if !errors.Is(err, os.ErrNotExist) {
		return der, err
	}
	template := &x509.Certificate{
		SerialNumber: big.NewInt(time.Now().UnixNano()),
		Subject:      pkix.Name{CommonName: "beamlink-pi"},
		NotBefore:    time.Unix(0, 0),
		NotAfter:     time.Date(2100, 1, 1, 0, 0, 0, 0, time.UTC),
		ExtKeyUsage:  []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
	}
	der, err = x509.CreateCertificate(rand.Reader, template, template, &key.PublicKey, key)
	if err != nil {
		return nil, err
	}
	return der, writeFile(path, der)
}
