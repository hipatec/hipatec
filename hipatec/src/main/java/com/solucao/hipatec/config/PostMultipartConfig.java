package com.solucao.hipatec.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Limite do parser: 5 MiB por arquivo e 1 MiB adicional para campos e envelope. */
@Configuration(proxyBeanMethods = false)
public class PostMultipartConfig {
    @Bean
    MultipartConfigElement multipartConfigElement() {
        return new MultipartConfigElement("", 5L * 1024 * 1024, 6L * 1024 * 1024, 0);
    }
}
