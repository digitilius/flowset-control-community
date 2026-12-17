/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * In-memory {@link MultipartFile} used to send a Flowable deployment resource or archive as the single {@code file}
 * part. The original filename is preserved because Flowable derives both the accepted extension and the default
 * resource name from it.
 */
public class ByteArrayMultipartFile implements MultipartFile {

    public static final String PART_NAME = "file";
    public static final String CONTENT_TYPE = MediaType.APPLICATION_OCTET_STREAM_VALUE;

    private final String originalFilename;
    private final byte[] content;

    public ByteArrayMultipartFile(@Nullable String originalFilename, byte[] content) {
        this.originalFilename = originalFilename;
        this.content = content != null ? content : new byte[0];
    }

    @Override
    public String getName() {
        return PART_NAME;
    }

    @Override
    @Nullable
    public String getOriginalFilename() {
        return originalFilename;
    }

    @Override
    public String getContentType() {
        return CONTENT_TYPE;
    }

    @Override
    public boolean isEmpty() {
        return content.length == 0;
    }

    @Override
    public long getSize() {
        return content.length;
    }

    @Override
    public byte[] getBytes() {
        return content.clone();
    }

    @Override
    public InputStream getInputStream() {
        return new ByteArrayInputStream(content);
    }

    @Override
    public void transferTo(File dest) throws IOException, IllegalStateException {
        Files.write(dest.toPath(), content);
    }

    @Override
    public void transferTo(Path dest) throws IOException, IllegalStateException {
        Files.write(dest, content);
    }
}
