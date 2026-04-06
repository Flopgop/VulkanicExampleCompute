package net.flamgop;

import org.jetbrains.annotations.NotNull;
import org.lwjgl.system.MemoryUtil;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

public class ResourceHelper {
    public static @NotNull ByteBuffer loadFromResources(@NotNull String path) throws IOException {
        try (InputStream inputStream = ResourceHelper.class.getClassLoader().getResourceAsStream(path)) {
            if (inputStream == null) {
                throw new FileNotFoundException(path);
            }
            ByteBuffer buffer = MemoryUtil.memAlloc(inputStream.available());
            buffer.put(inputStream.readAllBytes());
            buffer.flip();
            return buffer;
        }
    }
}