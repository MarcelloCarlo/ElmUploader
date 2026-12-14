package javax.microedition.rms;

public interface RecordEnumeration {
    boolean hasNextElement();
    boolean hasPreviousElement();
    int nextRecordId();
    int previousRecordId();
    byte[] nextRecord() throws RecordStoreException;
    byte[] previousRecord() throws RecordStoreException;
    int numRecords();
    void rebuild();
    void reset();
    void destroy();
    void keepUpdated(boolean keepUpdated);
}
