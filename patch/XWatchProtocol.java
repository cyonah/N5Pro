package nodomain.freeyourgadget.gadgetbridge.service.devices.infinix;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Wire protocol for the Infinix XWatch N5 Pro (XW5E), derived from a Bluetooth HCI capture.
 * No Android dependencies, so it can be unit tested on a plain JVM.  Java 8 compatible.
 *
 * Frame:  0xEE | len_lo | cmd | flags | idx | payload[len]
 *         len = len_lo | (flags bit4) << 8 | (flags bit5) << 9
 *         flags: bit0 response, bit1 continuation, bit2 wants-ack, bits4-5 length high bits
 * Payloads are protobuf messages.
 */
public final class XWatchProtocol {
    private XWatchProtocol() {
    }

    // ---------------------------------------------------------------- GATT
    public static final UUID SERVICE = UUID.fromString("0000fd35-0000-1000-8000-00805f9b34fb");
    /** Write Without Response from the phone; the watch answers with notifications here. */
    public static final UUID CHAR_COMMAND = UUID.fromString("00009231-0000-1000-8000-00805f9b34fb");
    /** Write Without Response + Notify; carried the bind reply (cmd 0x91) in the capture. */
    public static final UUID CHAR_SECONDARY = UUID.fromString("00009232-0000-1000-8000-00805f9b34fb");
    /** Read only; value {@code 08 04 10 80 20 18 6E}. */
    public static final UUID CHAR_INFO = UUID.fromString("00009233-0000-1000-8000-00805f9b34fb");

    // ------------------------------------------------------------ commands
    public static final int CMD_GOAL_QUERY = 0x20;
    public static final int CMD_GOAL_SET = 0x21;
    public static final int CMD_VERSION = 0x32;
    public static final int CMD_BATTERY = 0x33;
    public static final int CMD_STEPS = 0x34;
    public static final int CMD_SPORT_INFO = 0x35;
    public static final int CMD_HEART_RATE = 0x36;
    public static final int CMD_SLEEP = 0x38;
    public static final int CMD_CONTACT_ADD = 0x57;
    public static final int CMD_CONTACT_DELETE = 0x58;
    public static final int CMD_WEATHER = 0x5B;
    public static final int CMD_TIME_SYNC = 0x60;
    public static final int CMD_LANGUAGE = 0x61;
    public static final int CMD_BIND = 0x6E;
    public static final int CMD_BIND_REPLY = 0x91;
    public static final int CMD_RESPONSE = 0x92;

    /** Push-notification master switch: field 1 = 0 (off) or 1 (on). Seen in the 2 Dec capture. */
    public static final int CMD_NOTIFY_ENABLE = 0x26;
    /** Search wearable device (watch vibrates/rings): empty payload. Probable, from the 2 Dec capture. */
    public static final int CMD_FIND_WATCH = 0x64;
    /** Notification pushed to the watch. Verified byte for byte against 5 captured frames. */
    public static final int CMD_NOTIFICATION = 0x65;
    /** Field 3 of a notification: 1 = SMS app, 4 = WhatsApp (the only two seen); 0 = anything else (not captured). */
    public static final int NOTIF_TYPE_OTHER = 0;
    public static final int NOTIF_TYPE_SMS = 1;
    public static final int NOTIF_TYPE_WHATSAPP = 4;
    /** Watch settings seen in the 2 Dec capture; every one was answered with response code 0. */
    public static final int CMD_ALLDAY_HEART_RATE = 0x62;
    public static final int CMD_RAISE_TO_WAKE = 0x63;
    public static final int CMD_DND_TIMES = 0x68;
    /** Sent with every DND time change as {1: 0}; meaning unknown, copied as the vendor app does. */
    public static final int CMD_DND_MODE = 0x2e;
    public static final int CMD_WATER_SET = 0x2a;
    public static final int CMD_WATER_ENABLE = 0x6a;
    public static final int CMD_STAND_SET = 0x6b;
    public static final int CMD_STAND_ENABLE = 0x2c;
    public static final int CMD_TEMPERATURE_UNIT = 0x77;
    public static final int CMD_ALLDAY_STRESS = 0x7b;
    public static final int CMD_SCREEN_ON_TIME = 0x9a;
    /** Set one alarm: {1: slot, 2: hour, 3: minute, 5: enabled, 6: Unix seconds of today at that time}. Verified on a 06:05 alarm. */
    public static final int CMD_ALARM_SET = 0x81;
    /** Slots on the watch: a query (cmd 0x83) was answered with 5. Probable. */
    public static final int ALARM_SLOTS = 5;
    private static final int NOTIF_MAX_TITLE_BYTES = 64;
    private static final int NOTIF_MAX_TEXT_BYTES = 250;

    /** Watch-face / file transfer (decoded from a full capture). */
    public static final int CMD_FILE_START = 0x70;
    public static final int CMD_FILE_DATA = 0x71;
    /** Empty request; the watch answers with the active face: {1: type, 2: index, 3: round}. */
    public static final int CMD_DIAL_QUERY = 0xA7;
    public static final int FILE_TYPE_DOWNLOADED_FACE = 2;
    /** One block = eight 504-byte frames plus one 64-byte frame; the watch confirms every block. */
    public static final int FILE_BLOCK_SIZE = 4096;
    public static final int FILE_FRAME_PAYLOAD = 504;
    public static final int FILE_BLOCK_TAIL = 64;
    public static final int MAX_FACE_FILE_SIZE = 4 * 1024 * 1024;

    public static final int QUERY_TODAY = 0;
    public static final int QUERY_HISTORY = 1;

    public static final int MAX_PAYLOAD = 1023;

    // -------------------------------------------------------------- frames
    public static final class Frame {
        public final int cmd;
        public final int flags;
        public final int idx;
        public final byte[] payload;

        Frame(int cmd, int flags, int idx, byte[] payload) {
            this.cmd = cmd;
            this.flags = flags;
            this.idx = idx;
            this.payload = payload;
        }

        public boolean isResponse() {
            return (flags & 0x01) != 0;
        }

        public boolean isContinuation() {
            return (flags & 0x02) != 0;
        }
    }

    public static byte[] buildFrame(int cmd, byte[] payload) {
        return buildFrame(cmd, 0, 0, payload);
    }

    public static byte[] buildFrame(int cmd, int flags, int idx, byte[] payload) {
        final int n = payload.length;
        if (n > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payload too long for one frame: " + n);
        }
        final int f = (flags & ~0x30) | (((n >> 8) & 1) << 4) | (((n >> 9) & 1) << 5);
        final byte[] out = new byte[5 + n];
        out[0] = (byte) 0xEE;
        out[1] = (byte) n;
        out[2] = (byte) cmd;
        out[3] = (byte) f;
        out[4] = (byte) idx;
        System.arraycopy(payload, 0, out, 5, n);
        return out;
    }

    /** Collects notification/write values and returns complete frames. */
    public static final class Reassembler {
        private byte[] buf = new byte[0];
        private int skipped;

        public int getSkippedBytes() {
            return skipped;
        }

        public void reset() {
            buf = new byte[0];
        }

        public List<Frame> feed(final byte[] data) {
            final byte[] merged = new byte[buf.length + data.length];
            System.arraycopy(buf, 0, merged, 0, buf.length);
            System.arraycopy(data, 0, merged, buf.length, data.length);
            buf = merged;
            final List<Frame> out = new ArrayList<>();
            int pos = 0;
            while (pos < buf.length) {
                if ((buf[pos] & 0xFF) != 0xEE) {
                    pos++;
                    skipped++;
                    continue;
                }
                if (buf.length - pos < 5) {
                    break;
                }
                final int flags = buf[pos + 3] & 0xFF;
                final int n = (buf[pos + 1] & 0xFF) | (((flags >> 4) & 1) << 8) | (((flags >> 5) & 1) << 9);
                if (buf.length - pos < 5 + n) {
                    break;
                }
                out.add(new Frame(buf[pos + 2] & 0xFF, flags, buf[pos + 4] & 0xFF,
                        Arrays.copyOfRange(buf, pos + 5, pos + 5 + n)));
                pos += 5 + n;
            }
            buf = Arrays.copyOfRange(buf, pos, buf.length);
            return out;
        }
    }

    // ------------------------------------------------------------ protobuf
    /** One decoded protobuf field: either a varint ({@code data == null}) or a length-delimited blob. */
    public static final class Field {
        public final int number;
        public final long value;
        public final byte[] data;

        Field(int number, long value, byte[] data) {
            this.number = number;
            this.value = value;
            this.data = data;
        }

        public boolean isVarint() {
            return data == null;
        }
    }

    public static byte[] varint(long v) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        writeVarint(o, v);
        return o.toByteArray();
    }

    private static void writeVarint(final ByteArrayOutputStream o, long v) {
        while ((v & ~0x7FL) != 0) {
            o.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        o.write((int) v);
    }

    public static List<Field> parse(final byte[] b) {
        final List<Field> out = new ArrayList<>();
        int i = 0;
        while (i < b.length) {
            long key = 0;
            int shift = 0;
            int c;
            do {
                if (i >= b.length) throw new IllegalArgumentException("truncated key");
                c = b[i++] & 0xFF;
                key |= (long) (c & 0x7F) << shift;
                shift += 7;
            } while ((c & 0x80) != 0);
            final int number = (int) (key >>> 3);
            final int wire = (int) (key & 7);
            if (number == 0) throw new IllegalArgumentException("field number 0");
            if (wire == 0) {
                long v = 0;
                shift = 0;
                do {
                    if (i >= b.length) throw new IllegalArgumentException("truncated varint");
                    c = b[i++] & 0xFF;
                    v |= (long) (c & 0x7F) << shift;
                    shift += 7;
                } while ((c & 0x80) != 0);
                out.add(new Field(number, v, null));
            } else if (wire == 2) {
                long len = 0;
                shift = 0;
                do {
                    if (i >= b.length) throw new IllegalArgumentException("truncated length");
                    c = b[i++] & 0xFF;
                    len |= (long) (c & 0x7F) << shift;
                    shift += 7;
                } while ((c & 0x80) != 0);
                if (len < 0 || i + len > b.length) throw new IllegalArgumentException("truncated field");
                out.add(new Field(number, 0, Arrays.copyOfRange(b, i, i + (int) len)));
                i += (int) len;
            } else {
                throw new IllegalArgumentException("unsupported wire type " + wire);
            }
        }
        return out;
    }

    private static Field first(final List<Field> fs, final int number) {
        for (final Field f : fs) {
            if (f.number == number) return f;
        }
        return null;
    }

    private static long longOf(final List<Field> fs, final int number, final long dflt) {
        final Field f = first(fs, number);
        return f != null && f.isVarint() ? f.value : dflt;
    }

    private static List<byte[]> blobs(final List<Field> fs, final int number) {
        final List<byte[]> out = new ArrayList<>();
        for (final Field f : fs) {
            if (f.number == number && !f.isVarint()) out.add(f.data);
        }
        return out;
    }

    private static List<Integer> ints(final List<Field> fs, final int number) {
        final List<Integer> out = new ArrayList<>();
        for (final Field f : fs) {
            if (f.number != number) continue;
            if (f.isVarint()) {
                out.add((int) f.value);
            } else {
                for (final Field p : parse(packedAsFields(f.data))) {
                    out.add((int) p.value);
                }
            }
        }
        return out;
    }

    /** Turns packed varints into a synthetic field stream (field 1, wire type 0) so parse() can read them. */
    private static byte[] packedAsFields(final byte[] packed) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        int i = 0;
        while (i < packed.length) {
            o.write(0x08);
            int c;
            do {
                c = packed[i++] & 0xFF;
                o.write(c);
            } while ((c & 0x80) != 0 && i < packed.length);
        }
        return o.toByteArray();
    }

    // ------------------------------------------------------------- requests
    public static byte[] versionRequest() {
        return buildFrame(CMD_VERSION, new byte[0]);
    }

    public static byte[] batteryRequest() {
        return buildFrame(CMD_BATTERY, new byte[0]);
    }

    /** History query for cmd 0x34 / 0x36 / 0x38. Payload bytes match the capture: {@code 12 02 08 <q>}. */
    public static byte[] historyRequest(final int cmd, final int query) {
        return buildFrame(cmd, new byte[]{0x12, 0x02, 0x08, (byte) query});
    }

    /**
     * Time sync (cmd 0x60): field 1 = Unix seconds, field 2 = timezone value.
     * Hypothesis: the timezone value is hours * 100 (300 in the capture, taken in UTC+3).
     */
    public static byte[] timeSync(final long unixSeconds, final int tzValue) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x08);
        writeVarint(o, unixSeconds);
        o.write(0x10);
        writeVarint(o, tzValue);
        return buildFrame(CMD_TIME_SYNC, o.toByteArray());
    }

    /** Query a numeric setting/goal slot (cmd 0x20): field 1 = slot index. */
    public static byte[] goalQuery(final int index) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x08);
        writeVarint(o, index);
        return buildFrame(CMD_GOAL_QUERY, o.toByteArray());
    }

    /** Set a numeric setting/goal slot (cmd 0x21): field 1 = slot index, field 2 = value. */
    public static byte[] goalSet(final int index, final int value) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x08);
        writeVarint(o, index);
        o.write(0x10);
        writeVarint(o, value);
        return buildFrame(CMD_GOAL_SET, o.toByteArray());
    }

    /** Language setting (cmd 0x61): field 1 = language code string (e.g. "en"). */
    public static byte[] languageSync(final String langCode) {
        final byte[] bytes = langCode.getBytes(StandardCharsets.UTF_8);
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x0A);
        writeVarint(o, bytes.length);
        o.write(bytes, 0, bytes.length);
        return buildFrame(CMD_LANGUAGE, o.toByteArray());
    }

    /** Bind (cmd 0x6E): field 1 = 32-character identity string. How the watch validates it is unknown. */
    public static byte[] bind(final String identity) {
        final byte[] id = identity.getBytes(StandardCharsets.US_ASCII);
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x0A);
        writeVarint(o, id.length);
        o.write(id, 0, id.length);
        return buildFrame(CMD_BIND, o.toByteArray());
    }

    // ------------------------------------------------------- notifications and find

    /** Notification master switch (cmd 0x26): field 1 = 1 on, 0 off. */
    public static byte[] notificationsEnable(final boolean on) {
        return buildFrame(CMD_NOTIFY_ENABLE, new byte[]{0x08, (byte) (on ? 1 : 0)});
    }

    /** Search wearable device (cmd 0x64): empty payload. */
    public static byte[] findWatch() {
        return buildFrame(CMD_FIND_WATCH, new byte[0]);
    }

    /**
     * Notification (cmd 0x65): 1 = title (sender), 2 = text, 3 = type, 4 = app package name, 5 = 0, 6 = 0.
     * Text and title are cut on a character boundary so the frame stays well under the 1023-byte limit.
     */
    public static byte[] notification(final String title, final String text, final int type, final String packageName) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        writeString(o, 1, cutUtf8(title, NOTIF_MAX_TITLE_BYTES));
        writeString(o, 2, cutUtf8(text, NOTIF_MAX_TEXT_BYTES));
        o.write(0x18);
        writeVarint(o, type);
        writeString(o, 4, cutUtf8(packageName, 120));
        o.write(0x28);
        o.write(0);
        o.write(0x30);
        o.write(0);
        return buildFrame(CMD_NOTIFICATION, o.toByteArray());
    }

    private static void writeString(final ByteArrayOutputStream o, final int field, final byte[] bytes) {
        o.write((field << 3) | 2);
        writeVarint(o, bytes.length);
        o.write(bytes, 0, bytes.length);
    }

    /** UTF-8 bytes of s, at most max bytes, never ending in the middle of a character. */
    static byte[] cutUtf8(final String s, final int max) {
        if (s == null) {
            return new byte[0];
        }
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        int i = 0;
        while (i < s.length()) {
            final int cp = s.codePointAt(i);
            final byte[] b = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8);
            if (o.size() + b.length > max) {
                break;
            }
            o.write(b, 0, b.length);
            i += Character.charCount(cp);
        }
        return o.toByteArray();
    }

    // ------------------------------------------------------- watch settings

    private static byte[] fields(final long... numbers) {
        // numbers = field1, field2, ... ; every field is a varint
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = 0; i < numbers.length; i++) {
            o.write(((i + 1) << 3));
            writeVarint(o, numbers[i]);
        }
        return o.toByteArray();
    }

    /** On/off settings: cmd 0x62 all-day heart rate, 0x7b all-day stress, 0x6a / 0x2c reminders, 0x77 (1 = Fahrenheit). */
    public static byte[] flag(final int cmd, final boolean on) {
        return buildFrame(cmd, fields(on ? 1 : 0));
    }

    /** Two hours of the day: 0x63 raise to wake (07 to 19 seen) and 0x68 do not disturb (19 to 07 seen). Minutes are 0. */
    public static byte[] hourWindow(final int cmd, final int startHour, final int endHour) {
        return buildFrame(cmd, fields(startHour, 0, endHour, 0));
    }

    /** Do-not-disturb companion message sent with every time change: {1: 0}. */
    public static byte[] dndMode() {
        return buildFrame(CMD_DND_MODE, fields(0));
    }

    /**
     * One-time alarm (cmd 0x81). Field 4 (repeat) is left out as in the capture, which only has a one-time alarm.
     * The repeat encoding is unknown, so repeating alarms are not sent.
     */
    public static byte[] alarm(final int slot, final int hour, final int minute, final boolean enabled, final long unixSeconds) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x08);
        writeVarint(o, slot);
        o.write(0x10);
        writeVarint(o, hour);
        o.write(0x18);
        writeVarint(o, minute);
        o.write(0x28);
        writeVarint(o, enabled ? 1 : 0);
        o.write(0x30);
        writeVarint(o, unixSeconds);
        return buildFrame(CMD_ALARM_SET, o.toByteArray());
    }

    /** Screen-on time after a wrist raise in seconds (cmd 0x9a; 5 and 10 seen). */
    public static byte[] screenOnTime(final int seconds) {
        return buildFrame(CMD_SCREEN_ON_TIME, fields(seconds));
    }

    /** Drink-water reminder (cmd 0x2a): {1: interval minutes (60), 2: start hour, 3: start min, 4: end hour, 5: end min}. */
    public static byte[] drinkWater(final int intervalMinutes, final int startHour, final int endHour) {
        return buildFrame(CMD_WATER_SET, fields(intervalMinutes, startHour, 0, endHour, 0));
    }

    /** Stand reminder (cmd 0x6b): {1: 60, 2: 50, 3: start hour, 4: start min, 5: end hour, 6: end min}; 60 and 50 as captured. */
    public static byte[] standReminder(final int startHour, final int endHour) {
        return buildFrame(CMD_STAND_SET, fields(60, 50, startHour, 0, endHour, 0));
    }

    // ------------------------------------------------------- file transfer

    /** Start message: {1: name, 2: size, 3: type, 4: 0, 5: 0} (the zero fields are present in the capture). */
    public static byte[] fileStart(final String name, final int size, final int type) {
        final byte[] n = name.getBytes(StandardCharsets.US_ASCII);
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x0A);
        writeVarint(o, n.length);
        o.write(n, 0, n.length);
        o.write(0x10);
        writeVarint(o, size);
        o.write(0x18);
        writeVarint(o, type);
        o.write(0x20);
        o.write(0x00);
        o.write(0x28);
        o.write(0x00);
        return buildFrame(CMD_FILE_START, o.toByteArray());
    }

    /**
     * The frames of the block that starts at {@code offset}. A full block is eight 504-byte frames (flag
     * "continuation") and one 64-byte frame; a shorter last block is cut into frames of at most 504 bytes.
     * Reproduces the sequence seen in the capture byte for byte.
     */
    public static List<byte[]> faceBlockFrames(final byte[] data, final int offset) {
        final int blockLen = Math.min(FILE_BLOCK_SIZE, data.length - offset);
        final List<int[]> parts = new ArrayList<>();   // {start, length}
        int pos = offset;
        int left = blockLen;
        if (blockLen == FILE_BLOCK_SIZE) {
            for (int i = 0; i < 8; i++) {
                parts.add(new int[]{pos, FILE_FRAME_PAYLOAD});
                pos += FILE_FRAME_PAYLOAD;
            }
            parts.add(new int[]{pos, FILE_BLOCK_TAIL});
        } else {
            while (left > 0) {
                final int n = Math.min(FILE_FRAME_PAYLOAD, left);
                parts.add(new int[]{pos, n});
                pos += n;
                left -= n;
            }
        }
        final List<byte[]> frames = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            final int[] part = parts.get(i);
            final boolean last = i == parts.size() - 1;
            frames.add(buildFrame(CMD_FILE_DATA, last ? 0x00 : 0x02, i,
                    Arrays.copyOfRange(data, part[0], part[0] + part[1])));
        }
        return frames;
    }

    /** Returns null if the data looks like a watch-face file this watch accepted, otherwise the reason it does not. */
    public static String checkWatchFaceFile(final byte[] data) {
        if (data == null || data.length < 64) {
            return "file is too small";
        }
        if (data.length > MAX_FACE_FILE_SIZE) {
            return "file is too large";
        }
        if (data[0] != 'W' || data[1] != 'F' || data[2] != 'B' || data[3] != 0) {
            return "file does not start with the WFB marker";
        }
        final long declared = (data[8] & 0xFFL) | ((data[9] & 0xFFL) << 8) | ((data[10] & 0xFFL) << 16) | ((data[11] & 0xFFL) << 24);
        if (declared != data.length) {
            return "size in the file header (" + declared + ") does not match the file (" + data.length + " bytes)";
        }
        return null;
    }

    // -------------------------------------------------------------- replies
    public static String decodeVersion(final byte[] payload) {
        final Field f = first(parse(payload), 2);
        return f != null && !f.isVarint() ? new String(f.data, StandardCharsets.US_ASCII) : null;
    }

    /** Battery percentage, or -1 if absent. */
    public static int decodeBattery(final byte[] payload) {
        return (int) longOf(parse(payload), 1, -1);
    }

    public static final class IndexEntry {
        public final long date;
        public final int a;
        public final int b;

        IndexEntry(long date, int a, int b) {
            this.date = date;
            this.a = a;
            this.b = b;
        }
    }

    public static final class StepDay {
        public final long date;
        public final List<Integer> steps;
        public final int interval;

        StepDay(long date, List<Integer> steps, int interval) {
            this.date = date;
            this.steps = steps;
            this.interval = interval;
        }

        public int total() {
            int t = 0;
            for (final int s : steps) t += s;
            return t;
        }
    }

    public static final class HeartRateDay {
        public final long date;
        public final int intervalMinutes;
        /** One unsigned byte per slot; 0 = no reading. */
        public final byte[] readings;

        HeartRateDay(long date, int intervalMinutes, byte[] readings) {
            this.date = date;
            this.intervalMinutes = intervalMinutes;
            this.readings = readings;
        }
    }

    public static final class SleepSegment {
        public final long start;
        public final long end;
        public final int minutes;
        public final int state;
        public final int category;

        SleepSegment(long start, long end, int minutes, int state, int category) {
            this.start = start;
            this.end = end;
            this.minutes = minutes;
            this.state = state;
            this.category = category;
        }
    }

    public static final class SleepDay {
        public final long date;
        public final List<SleepSegment> segments;

        SleepDay(long date, List<SleepSegment> segments) {
            this.date = date;
            this.segments = segments;
        }
    }

    /** Index entries from a 0x34 / 0x36 / 0x38 reply (the summary form that precedes the real data). */
    public static List<IndexEntry> decodeIndex(final int cmd, final byte[] payload) {
        final List<IndexEntry> out = new ArrayList<>();
        for (final byte[] rec : blobs(parse(payload), 1)) {
            final List<Field> f = parse(rec);
            final Field marker = first(f, cmd == CMD_HEART_RATE ? 3 : 2);
            if (marker != null && !marker.isVarint()) continue; // this is a data record
            out.add(new IndexEntry(longOf(f, 1, 0), (int) longOf(f, 2, 0), (int) longOf(f, 3, 0)));
        }
        return out;
    }

    public static List<StepDay> decodeSteps(final byte[] payload) {
        final List<StepDay> out = new ArrayList<>();
        for (final byte[] rec : blobs(parse(payload), 1)) {
            final List<Field> f = parse(rec);
            final Field s = first(f, 2);
            if (s == null || s.isVarint()) continue;
            out.add(new StepDay(longOf(f, 1, 0), ints(f, 2), (int) longOf(f, 3, 0)));
        }
        return out;
    }

    public static List<HeartRateDay> decodeHeartRate(final byte[] payload) {
        final List<HeartRateDay> out = new ArrayList<>();
        for (final byte[] rec : blobs(parse(payload), 1)) {
            final List<Field> f = parse(rec);
            final Field l = first(f, 3);
            if (l == null || l.isVarint()) continue;
            out.add(new HeartRateDay(longOf(f, 1, 0), (int) longOf(f, 2, 0), l.data));
        }
        return out;
    }

    public static List<SleepDay> decodeSleep(final byte[] payload) {
        final List<SleepDay> out = new ArrayList<>();
        for (final byte[] rec : blobs(parse(payload), 1)) {
            final List<Field> f = parse(rec);
            final List<byte[]> segs = blobs(f, 2);
            if (segs.isEmpty()) continue;
            final List<SleepSegment> list = new ArrayList<>();
            for (final byte[] s : segs) {
                final List<Field> sf = parse(s);
                list.add(new SleepSegment(longOf(sf, 1, 0), longOf(sf, 2, 0), (int) longOf(sf, 3, 0),
                        (int) longOf(sf, 4, 0), (int) longOf(sf, 5, 0)));
            }
            out.add(new SleepDay(longOf(f, 1, 0), list));
        }
        return out;
    }

    /**
     * Phone-side checkpoint the app sends after each index reply: for every index entry
     * {date, 0, 0, a, a}, so the watch only sends what the phone does not already have.
     * Payload layout reproduced byte-for-byte from the capture.
     */
    public static byte[] checkpoint(final int cmd, final List<IndexEntry> entries) {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (final IndexEntry e : entries) {
            final ByteArrayOutputStream r = new ByteArrayOutputStream();
            r.write(0x08);
            writeVarint(r, e.date);
            r.write(0x10);
            r.write(0x00);
            r.write(0x18);
            r.write(0x00);
            r.write(0x20);
            writeVarint(r, e.a);
            r.write(0x28);
            writeVarint(r, e.a);
            final byte[] rec = r.toByteArray();
            o.write(0x0A);
            writeVarint(o, rec.length);
            o.write(rec, 0, rec.length);
        }
        return buildFrame(cmd, o.toByteArray());
    }
}
