package io.github.youtopia.release;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Writes down how to make a new APK out of an old one, so that the phone only downloads what has changed.
 *   java tools/release/MakePatch.java old.apk new.apk out.patch
 * ApkPatch.kt in the app reads it.
 *
 * After a change in the code nearly every address in it moves, so few long pieces stay the same, but many stay almost
 * the same. As in bsdiff, those are written as differences, byte by byte: nearly all zeros, which compress to nothing.
 *
 * The file: "YTP1", the size of the new APK (8 bytes), its SHA-256, and then compressed with deflate, until the APK is
 * whole: how many bytes to take from the old one adding the differences, how many new ones follow, how far to move in
 * the old one from where the taken ones start (all three as varints, the last one zigzag), the differences, the new ones.
 */
public final class MakePatch {
    /** Pieces shorter than this aren't looked for. */
    private static final int SEED = 12;
    private static final int HASH_BITS = 22;
    /** How many places with the same beginning to compare. */
    private static final int TRIES = 128;

    private final byte[] old;
    private final byte[] fresh;
    /** The last place in the old APK for each hash, and for each place the one before it with the same hash. */
    private final int[] last = new int[1 << HASH_BITS];
    private final int[] before;
    private int foundAt;

    private MakePatch(byte[] old, byte[] fresh) {
        this.old = old;
        this.fresh = fresh;
        before = new int[old.length];
        Arrays.fill(last, -1);
        for (int i = 0; i + SEED <= old.length; i++) {
            int hash = hash(old, i);
            before[i] = last[hash];
            last[hash] = i;
        }
    }

    public static void main(String[] args) throws IOException {
        Files.write(Path.of(args[2]), make(Files.readAllBytes(Path.of(args[0])), Files.readAllBytes(Path.of(args[1]))));
    }

    public static byte[] make(byte[] old, byte[] fresh) throws IOException {
        ByteArrayOutputStream patch = new ByteArrayOutputStream();
        DataOutputStream header = new DataOutputStream(patch);
        header.write("YTP1".getBytes(StandardCharsets.US_ASCII));
        header.writeLong(fresh.length);
        try {
            header.write(MessageDigest.getInstance("SHA-256").digest(fresh));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
        try (DeflaterOutputStream body = new DeflaterOutputStream(patch, new Deflater(Deflater.BEST_COMPRESSION), 1 << 16)) {
            new MakePatch(old, fresh).write(body);
        }
        return patch.toByteArray();
    }

    private void write(DeflaterOutputStream out) throws IOException {
        // Up to where the new APK is written, and the place in the old one it's been taken from.
        int written = 0;
        int taken = 0;
        int scan = 0;
        while (written < fresh.length) {
            // The next place that fits much better than going on from where we are.
            int shift = taken - written;
            int length = 0;
            int same = 0;
            int compared = scan;
            for (; scan < fresh.length; scan++) {
                length = find(scan);
                for (; compared < scan + length; compared++) if (isSame(compared, shift)) same++;
                if (length > 0 && length == same) {
                    // It's what we'd come to anyway.
                    scan += length;
                    compared = scan;
                    same = 0;
                    length = 0;
                    scan--;
                    continue;
                }
                if (length > same + 8) break;
                if (compared > scan) {
                    if (isSame(scan, shift)) same--;
                } else {
                    compared = scan + 1;
                }
            }
            scan = Math.min(scan, fresh.length);
            int next = scan < fresh.length ? foundAt : 0;

            // How far the piece before goes on being alike, and from where the found one starts to be.
            int forward = 0;
            for (int i = 0, score = 0, best = 0; written + i < scan && taken + i < old.length; ) {
                if (old[taken + i] == fresh[written + i]) score++;
                i++;
                if (score * 2 - i > best * 2 - forward) {
                    best = score;
                    forward = i;
                }
            }
            int back = 0;
            if (scan < fresh.length) {
                for (int i = 1, score = 0, best = 0; scan - i >= written && next - i >= 0; i++) {
                    if (old[next - i] == fresh[scan - i]) score++;
                    if (score * 2 - i > best * 2 - back) {
                        best = score;
                        back = i;
                    }
                }
            }
            int overlap = written + forward - (scan - back);
            if (overlap > 0) {
                int split = 0;
                for (int i = 0, score = 0, best = 0; i < overlap; i++) {
                    if (fresh[written + forward - overlap + i] == old[taken + forward - overlap + i]) score++;
                    if (fresh[scan - back + i] == old[next - back + i]) score--;
                    if (score > best) {
                        best = score;
                        split = i + 1;
                    }
                }
                forward += split - overlap;
                back -= split;
            }

            int added = scan - back - (written + forward);
            int move = next - back - taken;
            varint(out, forward);
            varint(out, added);
            varint(out, (move << 1) ^ (move >> 31));
            for (int i = 0; i < forward; i++) out.write(fresh[written + i] - old[taken + i]);
            out.write(fresh, written + forward, added);
            written = scan - back;
            taken = next - back;
            scan += length;
        }
    }

    private boolean isSame(int at, int shift) {
        int place = at + shift;
        return place >= 0 && place < old.length && old[place] == fresh[at];
    }

    /** The length of the longest piece of the old APK that comes next in the new one, its place in {@link #foundAt}. */
    private int find(int at) {
        if (at + SEED > fresh.length) return 0;
        int longest = 0;
        int place = last[hash(fresh, at)];
        for (int i = 0; i < TRIES && place >= 0; i++, place = before[place]) {
            int length = Arrays.mismatch(old, place, old.length, fresh, at, fresh.length);
            if (length < 0) length = fresh.length - at;
            if (length > longest) {
                longest = length;
                foundAt = place;
            }
        }
        return longest >= SEED ? longest : 0;
    }

    private static int hash(byte[] bytes, int at) {
        int hash = 0;
        for (int i = 0; i < SEED; i++) hash = hash * 0x01000193 + bytes[at + i];
        return (hash * 0x9E3779B1) >>> (32 - HASH_BITS);
    }

    private static void varint(DeflaterOutputStream out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.write(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }
}
