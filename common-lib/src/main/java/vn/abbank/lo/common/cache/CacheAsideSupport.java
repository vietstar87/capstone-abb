package vn.abbank.lo.common.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Redis cache-aside only (constitution II). Redis is never the source of truth and a Redis failure never
 * fails a request: errors degrade to a cache miss.
 */
@Component
public class CacheAsideSupport {

  private static final Logger log = LoggerFactory.getLogger(CacheAsideSupport.class);
  public static final Duration DEFAULT_TTL = Duration.ofSeconds(30);

  private final StringRedisTemplate redis;
  private final ObjectMapper mapper;

  public CacheAsideSupport(StringRedisTemplate redis, ObjectMapper mapper) {
    this.redis = redis;
    this.mapper = mapper;
  }

  public <T> Optional<T> get(String key, Class<T> type) {
    try {
      String json = redis.opsForValue().get(key);
      return json == null ? Optional.empty() : Optional.of(mapper.readValue(json, type));
    } catch (Exception e) {
      log.warn("cache read failed for {}: {}", key, e.toString());
      return Optional.empty();
    }
  }

  public void put(String key, Object value) {
    try {
      redis.opsForValue().set(key, mapper.writeValueAsString(value), DEFAULT_TTL);
    } catch (JsonProcessingException | RuntimeException e) {
      log.warn("cache write failed for {}: {}", key, e.toString());
    }
  }

  public void evict(String key) {
    try {
      redis.delete(key);
    } catch (RuntimeException e) {
      log.warn("cache evict failed for {}: {}", key, e.toString());
    }
  }

  /** Cache-aside read: hit returns cached value, miss loads from the database and stores. */
  public <T> T getOrLoad(String key, Class<T> type, Supplier<T> loader) {
    Optional<T> hit = get(key, type);
    if (hit.isPresent()) {
      return hit.get();
    }
    T value = loader.get();
    if (value != null) {
      put(key, value);
    }
    return value;
  }
}
