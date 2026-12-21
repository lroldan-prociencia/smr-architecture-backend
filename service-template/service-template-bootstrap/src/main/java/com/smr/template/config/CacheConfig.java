package com.smr.template.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.cache.autoconfigure.CacheProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;

/**
 * Caché distribuida con Redis: valores serializados en JSON (nunca serialización binaria JDK),
 * TTL obligatorio tomado de {@code spring.cache.redis.time-to-live} y degradación controlada hacia
 * la base de datos cuando Redis no está disponible.
 */
@Slf4j
@Configuration
@EnableCaching
@EnableConfigurationProperties(CacheProperties.class)
public class CacheConfig implements CachingConfigurer {

    /**
     * Restringe los tipos deserializables a los records propios del servicio y a tipos estándar del
     * JDK, evitando deserialización polimórfica arbitraria.
     */
    private static final PolymorphicTypeValidator TYPE_VALIDATOR = BasicPolymorphicTypeValidator.builder()
            .allowIfSubType("com.smr.template.")
            .allowIfSubType("java.util.")
            .allowIfSubType("java.time.")
            .allowIfSubType("java.math.")
            .allowIfSubType("java.lang.")
            .build();

    @Bean
    RedisCacheConfiguration redisCacheConfiguration(CacheProperties cacheProperties) {
        CacheProperties.Redis redis = cacheProperties.getRedis();
        if (redis.getTimeToLive() == null) {
            throw new IllegalStateException("Debe configurarse spring.cache.redis.time-to-live: toda región de caché requiere TTL");
        }

        GenericJacksonJsonRedisSerializer valueSerializer = GenericJacksonJsonRedisSerializer.builder()
                .enableDefaultTyping(TYPE_VALIDATOR)
                .build();

        RedisCacheConfiguration configuration = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(redis.getTimeToLive())
                .serializeKeysWith(SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(SerializationPair.fromSerializer(valueSerializer));

        if (!redis.isCacheNullValues()) {
            configuration = configuration.disableCachingNullValues();
        }
        if (redis.getKeyPrefix() != null) {
            configuration = configuration.prefixCacheNameWith(redis.getKeyPrefix());
        }
        if (!redis.isUseKeyPrefix()) {
            configuration = configuration.disableKeyPrefix();
        }
        return configuration;
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new DegradedCacheErrorHandler();
    }

    /**
     * Registra el fallo de Redis como {@code WARN} y no propaga la excepción: el método anotado se
     * ejecuta igualmente contra la base de datos. No registra claves ni valores (pueden contener PII).
     */
    static final class DegradedCacheErrorHandler implements CacheErrorHandler {

        @Override
        public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
            logDegradation("get", cache, exception);
        }

        @Override
        public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
            logDegradation("put", cache, exception);
        }

        @Override
        public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
            logDegradation("evict", cache, exception);
        }

        @Override
        public void handleCacheClearError(RuntimeException exception, Cache cache) {
            logDegradation("clear", cache, exception);
        }

        private static void logDegradation(String operation, Cache cache, RuntimeException exception) {
            log.warn("Caché no disponible, se continúa sin caché: operation={}, cache={}, error={}",
                    operation, cache.getName(), exception.getClass().getSimpleName());
        }
    }
}
