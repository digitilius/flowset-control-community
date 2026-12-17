/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.configuration;

import io.flowset.control.restsupport.flowable.FlowableFeignErrorDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class FlowableFeignConfiguration {

    /**
     * Error decoder of Flowable clients. Not a primary bean: the Camunda decoder stays the one injected into
     * Camunda Feign clients.
     */
    @Bean("control_FlowableFeignErrorDecoder")
    public FlowableFeignErrorDecoder flowableFeignErrorDecoder() {
        return new FlowableFeignErrorDecoder();
    }
}
