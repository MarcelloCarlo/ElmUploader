package javax.microedition.rms;

/**
 * Desktop-only shim — never called by the NFS test, but ServerCfg
 * references these at class level so they must exist to compile.
 */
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
}
