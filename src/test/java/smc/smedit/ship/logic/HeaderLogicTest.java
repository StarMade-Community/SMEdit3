package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import org.junit.jupiter.api.Test;

import smc.smedit.ship.data.Header;

/** The classic header.smbph reader, on its own format and on a newer one it can't read. */
class HeaderLogicTest {

    private static byte[] header(int manifestLen, int entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0);
        out.writeInt(0);
        for (int i = 0; i < 6; i++) {
            out.writeFloat(i);
        }
        out.writeInt(manifestLen);
        for (int i = 0; i < entries; i++) {
            out.writeShort(5 + i);
            out.writeInt(10 * i);
        }
        return bytes.toByteArray();
    }

    @Test
    void readsAClassicManifest() throws IOException {
        Header h = HeaderLogic.readFile(new ByteArrayInputStream(header(2, 2)), true);
        assertEquals(2, h.getManifest().length);
        assertEquals(6, h.getManifest()[1].getBlockID());
    }

    /** A newer header misread as this one gives a wild length: a parse error, not a huge allocation. */
    @Test
    void aWildManifestLengthIsAParseError() {
        assertThrows(IOException.class, () -> HeaderLogic.readFile(new ByteArrayInputStream(header(0x7F000000, 0)), true));
        assertThrows(IOException.class, () -> HeaderLogic.readFile(new ByteArrayInputStream(header(-3, 0)), true));
    }
}
