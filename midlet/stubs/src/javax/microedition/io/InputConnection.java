package javax.microedition.io;

import java.io.InputStream;

public interface InputConnection extends Connection {
    InputStream openInputStream();
}
