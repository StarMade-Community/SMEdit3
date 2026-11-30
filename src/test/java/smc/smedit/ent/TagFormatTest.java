package smc.smedit.ent;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.jupiter.api.Test;

import smc.smedit.ent.data.Tag;
import smc.smedit.ent.data.TagType;
import smc.smedit.ent.logic.EntityLogic;
import smc.smedit.ent.logic.TagLogic;

/** StarMade's newer tag types and unnamed struct members (-ordinal type byte) survive both readers. */
class TagFormatTest {

    @Test
    void newTypesAndUnnamedMembersRoundTrip() throws IOException {
        float[] v4 = {1, 2, 3, 4};
        float[] m3 = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        float[] m4 = new float[16];
        m4[15] = 7;
        Tag root = new Tag(TagType.STRUCT, "root", new Tag[] {
            new Tag(TagType.VECTOR4f, "v4", v4),
            new Tag(TagType.MATRIX3f, "m3", m3),
            new Tag(TagType.MATRIX4f, "m4", m4),
            new Tag(TagType.NOTHING, "n", null),
            new Tag(TagType.INT, null, 42), // unnamed: written as -ordinal, no name
            new Tag(TagType.FINISH, null, null),
        });

        for (int pass = 0; pass < 2; pass++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            Tag back;
            if (pass == 0) {
                EntityLogic.writeFile(root, out, true);
                back = EntityLogic.readFile(new ByteArrayInputStream(out.toByteArray()), true);
            } else {
                TagLogic.writeFile(root, out, true);
                back = TagLogic.readFile(new ByteArrayInputStream(out.toByteArray()), true);
            }
            Tag[] m = (Tag[]) back.getValue();
            assertEquals(6, m.length);
            assertArrayEquals(v4, (float[]) m[0].getValue());
            assertArrayEquals(m3, (float[]) m[1].getValue());
            assertArrayEquals(m4, (float[]) m[2].getValue());
            assertEquals(TagType.NOTHING, m[3].getType());
            assertNull(m[4].getName());
            assertEquals(42, m[4].getValue());
            assertEquals(TagType.FINISH, m[5].getType());
        }
    }
}
