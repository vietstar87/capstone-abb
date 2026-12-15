package vn.abbank.lo.common.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Serialises/parses envelopes and validates them against the JSON Schemas under
 * {@code contracts/events} (packaged on the classpath at {@code contracts/events}).
 */
@Component
public class EnvelopeCodec {

  private static final String BASE = "contracts/events/";

  private final ObjectMapper mapper;
  private final JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
  private final Map<String, JsonSchema> cache = new ConcurrentHashMap<>();

  public EnvelopeCodec(ObjectMapper mapper) {
    this.mapper = mapper.copy().findAndRegisterModules();
    this.mapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  public ObjectMapper mapper() {
    return mapper;
  }

  /** Validates (envelope + payload schema for the event type) then serialises. Used by producers. */
  public String serialize(EventEnvelope envelope) {
    JsonNode tree = mapper.valueToTree(envelope);
    validate(tree);
    try {
      return mapper.writeValueAsString(tree);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("cannot serialise envelope", e);
    }
  }

  /** Parses and validates a consumed record value; anything wrong is a {@link PoisonMessageException}. */
  public EventEnvelope parse(String value) {
    if (value == null) {
      throw new PoisonMessageException("null record value");
    }
    JsonNode tree;
    try {
      tree = mapper.readTree(value);
    } catch (IOException e) {
      throw new PoisonMessageException("record is not valid JSON", e);
    }
    validate(tree);
    try {
      return mapper.treeToValue(tree, EventEnvelope.class);
    } catch (JsonProcessingException e) {
      throw new PoisonMessageException("record does not match the envelope", e);
    }
  }

  private void validate(JsonNode tree) {
    Set<ValidationMessage> errors = schema("envelope.schema.json").validate(tree);
    if (!errors.isEmpty()) {
      throw new PoisonMessageException("envelope schema violation: " + summarize(errors));
    }
    JsonNode type = tree.get("eventType");
    if (type == null || !type.isTextual()) {
      throw new PoisonMessageException("missing eventType");
    }
    if (!type.asText().matches("[A-Za-z]+")) {
      throw new PoisonMessageException("illegal eventType");
    }
    Set<ValidationMessage> payloadErrors =
        schema("payloads/" + type.asText() + ".schema.json").validate(tree.get("payload"));
    if (!payloadErrors.isEmpty()) {
      throw new PoisonMessageException("payload schema violation: " + summarize(payloadErrors));
    }
  }

  private JsonSchema schema(String name) {
    return cache.computeIfAbsent(name, n -> {
      try (InputStream in = getClass().getClassLoader().getResourceAsStream(BASE + n)) {
        if (in == null) {
          throw new PoisonMessageException("no schema for " + n);
        }
        return factory.getSchema(in);
      } catch (IOException e) {
        throw new IllegalStateException("cannot load schema " + n, e);
      }
    });
  }

  private static String summarize(Set<ValidationMessage> errors) {
    return errors.stream().map(ValidationMessage::getMessage).limit(3).collect(Collectors.joining("; "));
  }
}
