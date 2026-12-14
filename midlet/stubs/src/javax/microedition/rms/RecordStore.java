package javax.microedition.rms;

public class RecordStore {
    public static RecordStore openRecordStore(String recordStoreName,
            boolean createIfNecessary) throws RecordStoreException {
        return null;
    }
    public int addRecord(byte[] data, int offset, int numBytes)
            throws RecordStoreException {
        return 0;
    }
    public byte[] getRecord(int recordId) throws RecordStoreException {
        return null;
    }
    public void setRecord(int recordId, byte[] newData, int offset, int numBytes)
            throws RecordStoreException {
    }
    public int getNumRecords() throws RecordStoreException {
        return 0;
    }
    public void closeRecordStore() throws RecordStoreException {
    }
    public void deleteRecord(int recordId) throws RecordStoreException {
    }
    public RecordEnumeration enumerateRecords(RecordFilter filter,
            RecordComparator comparator, boolean keepUpdated)
            throws RecordStoreException {
        return null;
    }
}
