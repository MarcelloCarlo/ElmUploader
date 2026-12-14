/**
 * XDR serialization buffer — CLDC 1.1 port of the albumX10 XdrBuffer.
 * Pure byte manipulation, no heap surprises.
 */
public class XdrBuffer {

    private byte[] mData;
    private int mPos;
    private int mLimit;

    public XdrBuffer(int capacity) {
        mData = new byte[capacity];
        mPos = 0;
        mLimit = capacity;
    }

    public XdrBuffer(byte[] data) {
        mData = data;
        mPos = 0;
        mLimit = data.length;
    }

    public void writeInt(int val) {
        ensureCapacity(4);
        mData[mPos++] = (byte) (val >> 24);
        mData[mPos++] = (byte) (val >> 16);
        mData[mPos++] = (byte) (val >> 8);
        mData[mPos++] = (byte) val;
    }

    public void writeLong(long val) {
        writeInt((int) (val >> 32));
        writeInt((int) val);
    }

    public void writeOpaque(byte[] data) {
        if (data == null) {
            writeInt(0);
            return;
        }
        writeInt(data.length);
        writeOpaqueFixed(data);
    }

    public void writeOpaqueFixed(byte[] data) {
        ensureCapacity(data.length + pad(data.length));
        System.arraycopy(data, 0, mData, mPos, data.length);
        mPos += data.length;
        int padding = pad(data.length);
        for (int i = 0; i < padding; i++) {
            mData[mPos++] = 0;
        }
    }

    public void writeString(String s) {
        try {
            byte[] bytes = s.getBytes("UTF-8");
            writeOpaque(bytes);
        } catch (java.io.UnsupportedEncodingException e) {
            writeOpaque(s.getBytes());
        }
    }

    public void writeBool(boolean val) {
        writeInt(val ? 1 : 0);
    }

    public int readInt() {
        int val = ((mData[mPos] & 0xFF) << 24)
                | ((mData[mPos + 1] & 0xFF) << 16)
                | ((mData[mPos + 2] & 0xFF) << 8)
                | (mData[mPos + 3] & 0xFF);
        mPos += 4;
        return val;
    }

    public long readLong() {
        long high = readInt() & 0xFFFFFFFFL;
        long low = readInt() & 0xFFFFFFFFL;
        return (high << 32) | low;
    }

    public byte[] readOpaque() {
        int len = readInt();
        if (len < 0 || len > remaining()) {
            throw new RuntimeException("XDR: bad opaque length " + len);
        }
        byte[] data = new byte[len];
        System.arraycopy(mData, mPos, data, 0, len);
        mPos += len;
        mPos += pad(len);
        return data;
    }

    public String readString() {
        byte[] data = readOpaque();
        try {
            return new String(data, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return new String(data);
        }
    }

    public boolean readBool() {
        return readInt() != 0;
    }

    public void skip(int bytes) {
        mPos += bytes;
    }

    public int getPosition() {
        return mPos;
    }

    public int remaining() {
        return mLimit - mPos;
    }

    public byte[] getBytes() {
        byte[] result = new byte[mPos];
        System.arraycopy(mData, 0, result, 0, mPos);
        return result;
    }

    private int pad(int len) {
        int mod = len % 4;
        return mod == 0 ? 0 : 4 - mod;
    }

    private void ensureCapacity(int needed) {
        if (mPos + needed > mData.length) {
            int newLen = Math.max(mData.length * 2, mPos + needed);
            byte[] newData = new byte[newLen];
            System.arraycopy(mData, 0, newData, 0, mPos);
            mData = newData;
            mLimit = newLen;
        }
    }
}
