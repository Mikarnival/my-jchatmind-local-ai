package com.mika.jchatmind.web;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.mika.jchatmind.web.dto.ChatRequest;
import com.mika.jchatmind.web.dto.RagQueryRequest;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.lang.reflect.Type;
import java.util.List;

/** Strict JSON reading only for public request records; never mutates the shared AI/domain mapper. */
@Configuration(proxyBeanMethods = false)
public class ApiWebMvcConfiguration implements WebMvcConfigurer {
    private final ObjectMapper requestMapper;

    @SuppressWarnings("deprecation")
    public ApiWebMvcConfiguration(ObjectMapper mapper) {
        requestMapper = mapper.copy().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        for (var shape : new CoercionInputShape[]{CoercionInputShape.Integer, CoercionInputShape.Float, CoercionInputShape.Boolean}) {
            requestMapper.coercionConfigFor(LogicalType.Textual).setCoercion(shape, CoercionAction.Fail);
        }
        requestMapper.coercionConfigFor(LogicalType.Integer).setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
        requestMapper.coercionConfigFor(LogicalType.Float).setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail);
    }

    @Override public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.add(0, new MappingJackson2HttpMessageConverter(requestMapper) {
            @Override public boolean canRead(Class<?> type, MediaType mediaType) {
                return isRequest(type) && super.canRead(type, mediaType);
            }
            @Override public boolean canRead(Type type, Class<?> context, MediaType mediaType) {
                return isRequest(type) && super.canRead(type, context, mediaType);
            }
            @Override public boolean canWrite(Class<?> type, MediaType mediaType) { return false; }
            @Override public boolean canWrite(Type type, Class<?> clazz, MediaType mediaType) { return false; }
            private boolean isRequest(Type type) { return type == ChatRequest.class || type == RagQueryRequest.class; }
        });
    }
}
