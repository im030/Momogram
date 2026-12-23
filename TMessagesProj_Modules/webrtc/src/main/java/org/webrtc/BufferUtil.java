// SPDX-License-Identifier: LicenseRef-AGPLNC-1.0
package org.webrtc;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;

public final class BufferUtil {
    public static void clear(Buffer buffer) {
        if (buffer == null) return;

        buffer.clear();

        if (!buffer.hasArray() || buffer.isReadOnly()) return;

        if (buffer instanceof ByteBuffer) {
            Arrays.fill(((ByteBuffer) buffer).array(), (byte) 0);
        } else if (buffer instanceof FloatBuffer) {
            Arrays.fill(((FloatBuffer) buffer).array(), 0.0f);
        } else if (buffer instanceof IntBuffer) {
            Arrays.fill(((IntBuffer) buffer).array(), 0);
        } else if (buffer instanceof ShortBuffer) {
            Arrays.fill(((ShortBuffer) buffer).array(), (short) 0);
        }
    }
}
