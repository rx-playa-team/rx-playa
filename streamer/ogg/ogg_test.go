package ogg

import (
	"bytes"
	"testing"
)

// A packet big enough to fill the lacing table exactly must still produce a
// page whose header count matches the table.
func TestFullLacingTable(t *testing.T) {
	for _, size := range []int{255, 255 * 254, 255 * 255, 255*255 + 1, 200000} {
		var buf bytes.Buffer
		w := NewWriter(&buf, 1)
		if err := w.WritePacket(make([]byte, size)); err != nil {
			t.Fatal(err)
		}
		if err := w.FlushEOS(); err != nil {
			t.Fatal(err)
		}
		b := buf.Bytes()
		for i := 0; i < len(b); {
			if string(b[i:i+4]) != "OggS" {
				t.Fatalf("size %d: no page header at %d", size, i)
			}
			if i+27 > len(b) {
				t.Fatalf("size %d: truncated page header at %d", size, i)
			}
			nseg := int(b[i+26])
			if nseg == 0 {
				t.Fatalf("size %d: empty segment table at %d", size, i)
			}
			if i+27+nseg > len(b) {
				t.Fatalf("size %d: truncated segment table at %d", size, i)
			}
			body := 0
			for k := 0; k < nseg; k++ {
				body += int(b[i+27+k])
			}
			if body == 0 && (b[i+5]&0x01) == 0 {
				t.Fatalf("size %d: non-continuation page with empty body at %d", size, i)
			}
			if i+27+nseg+body > len(b) {
				t.Fatalf("size %d: page body past end at %d", size, i)
			}
			i += 27 + nseg + body
		}
	}
}
