package org.devio.takephoto.uitl;

/**
 * Recognize the main JPEG end marker during a stream copy. Thumbnail data in
 * length-delimited segments and bytes after EOI (e.g. motion photos) are opaque.
 * This checks framing, not pixel integrity. Non-JPEG streams are ignored.
 */
final class JpegEnd {
    private enum State { FIRST, SOI, PREFIX, MARKER, HIGH, LOW, SKIP, SCAN, DONE, INVALID }

    private State state = State.FIRST;
    private boolean inScan;
    private int remaining;

    boolean complete() {
        return state == State.DONE;
    }

    void accept(byte[] data, int count) {
        int i = 0;
        while (i < count) {
            if (state == State.SKIP) {
                int n = Math.min(remaining, count - i);
                remaining -= n;
                i += n;
                if (remaining == 0) state = inScan ? State.SCAN : State.PREFIX;
                continue;
            }
            if (state == State.SCAN) {
                while (i < count && data[i] != (byte) 0xff) i++;
                if (i == count) return;
                i++;
                state = State.MARKER;
                continue;
            }
            int b = data[i++] & 0xff;
            switch (state) {
                case FIRST:
                    state = b == 0xff ? State.SOI : State.INVALID;
                    break;
                case SOI:
                    state = b == 0xd8 ? State.PREFIX : State.INVALID;
                    break;
                case PREFIX:
                    state = b == 0xff ? State.MARKER : State.INVALID;
                    break;
                case MARKER:
                    if (b == 0xff) break; // marker fill
                    if (b == 0xd9) {
                        state = inScan ? State.DONE : State.INVALID;
                    } else if (b == 0 || (b >= 0xd0 && b <= 0xd7)) {
                        state = inScan ? State.SCAN : State.INVALID; // stuffing or restart
                    } else if (b == 1) {
                        state = inScan ? State.SCAN : State.PREFIX;
                    } else if (b == 0xd8) {
                        state = State.INVALID;
                    } else {
                        inScan = b == 0xda || (inScan && b == 0xdc); // SOS or DNL
                        state = State.HIGH;
                    }
                    break;
                case HIGH:
                    remaining = b << 8;
                    state = State.LOW;
                    break;
                case LOW:
                    remaining += b - 2;
                    state = remaining < 0 ? State.INVALID : State.SKIP;
                    break;
                default:
                    return;
            }
        }
    }
}
