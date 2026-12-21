package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

public final class AgentJson {
  private static final JsonMapper JSON = JsonMapper.builder().addModule(new Jdk8Module())
      .addModule(new JavaTimeModule()).build();

  private AgentJson() {
  }

  public static String encode(Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (final JsonProcessingException error) {
      throw new IllegalArgumentException("Invalid agent payload.", error);
    }
  }

  public static <T> T decode(String value, Class<T> type) {
    try {
      return JSON.readValue(value, type);
    } catch (final JsonProcessingException error) {
      throw new IllegalArgumentException("Incompatible agent payload.", error);
    }
  }
}
