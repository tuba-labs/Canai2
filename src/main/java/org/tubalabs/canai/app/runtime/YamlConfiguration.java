package org.tubalabs.canai.app.runtime;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.tubalabs.canai.tools.RepositoryYaml;

@Configuration(proxyBeanMethods = false)
class YamlConfiguration {
  // Keep Spring Boot's auto-configured JSON mapper as the default ObjectMapper.
  @Bean(defaultCandidate = false)
  YAMLMapper yamlMapper() {
    return RepositoryYaml.builder().build();
  }
}
