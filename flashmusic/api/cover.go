package api

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"
)

// errNoCover is the ordinary "this file has no embedded picture" answer.
var errNoCover = errors.New("api: no embedded cover")

// coverPath is where the extracted picture for a track lives: one file per
// master version, named by the hash of its path, size and mtime so replacing
// or re-tagging the file yields a new cached picture.
func (s *Server) coverPath(master string, fi os.FileInfo) string {
	h := sha256.New()
	fmt.Fprintf(h, "%s|%d|%d", master, fi.Size(), fi.ModTime().UnixNano())
	return filepath.Join(s.ArtDir, hex.EncodeToString(h.Sum(nil)[:8])+".jpg")
}

// cover returns the cached picture for master, extracting it on first use.
//
// ffmpeg writes the file already scaled: a phone draws a cover at a few hundred
// pixels, and a 3000px scan from a FLAC costs the listener bandwidth on every
// shelf they scroll past.
func (s *Server) cover(ctx context.Context, master string) (string, error) {
	if s.ArtDir == "" {
		return "", errNoCover
	}
	masterInfo, err := os.Stat(master)
	if err != nil {
		return "", err
	}
	dst := s.coverPath(master, masterInfo)
	if fi, err := os.Stat(dst); err == nil && fi.Size() > 0 {
		return dst, nil
	}
	if err := os.MkdirAll(filepath.Dir(dst), 0o755); err != nil {
		return "", err
	}
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	tmpFile, err := os.CreateTemp(filepath.Dir(dst), filepath.Base(dst)+".tmp-*")
	if err != nil {
		return "", err
	}
	tmp := tmpFile.Name()
	_ = tmpFile.Close()
	cfg := []string{"-v", "error", "-y", "-i", master,
		"-an", "-frames:v", "1",
		"-vf", "scale='min(640,iw)':-2",
		"-f", "image2", "-c:v", "mjpeg", "-q:v", "4", tmp}
	if out, err := exec.CommandContext(ctx, "ffmpeg", cfg...).CombinedOutput(); err != nil {
		_ = os.Remove(tmp)
		msg := strings.TrimSpace(string(out))
		// A file with no picture stream is ffmpeg's most ordinary refusal here;
		// any other failure (missing binary, corrupt master, timeout) must keep
		// its error so the handler answers 500 rather than claiming no cover.
		if msg == "" || strings.Contains(msg, "does not contain any stream") ||
			strings.Contains(msg, "matches no streams") {
			return "", errNoCover
		}
		return "", fmt.Errorf("ffmpeg cover %s: %w: %s", master, err, msg)
	}
	if fi, err := os.Stat(tmp); err != nil || fi.Size() == 0 {
		_ = os.Remove(tmp)
		return "", errNoCover
	}
	if err := os.Chmod(tmp, 0o644); err != nil {
		_ = os.Remove(tmp)
		return "", err
	}
	if err := os.Rename(tmp, dst); err != nil {
		_ = os.Remove(tmp)
		return "", err
	}
	return dst, nil
}
