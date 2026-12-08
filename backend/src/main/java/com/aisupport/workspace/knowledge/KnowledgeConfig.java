package com.aisupport.workspace.knowledge;

import com.aisupport.workspace.config.KnowledgeProperties;
import jakarta.servlet.MultipartConfigElement;
import org.springframework.boot.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/**
 * Multipart limits from the single setting {@code UPLOAD_MAX_SIZE_MB}, so the servlet container refuses an
 * oversized upload (413) before it is read into memory. The request may be slightly larger than the file
 * (the title and multipart boundaries). {@link UploadValidator} checks the size again.
 */
@Configuration(proxyBeanMethods = false)
class KnowledgeConfig {

    private static final DataSize FORM_OVERHEAD = DataSize.ofKilobytes(64);

    @Bean
    MultipartConfigElement multipartConfigElement(KnowledgeProperties properties) {
        MultipartConfigFactory factory = new MultipartConfigFactory();
        factory.setMaxFileSize(properties.maxFileSize());
        factory.setMaxRequestSize(DataSize.ofBytes(properties.maxFileSize().toBytes() + FORM_OVERHEAD.toBytes()));
        return factory.createMultipartConfig();
    }
}
