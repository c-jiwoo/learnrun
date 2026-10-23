package com.learnrun.feedback.input;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 입력 항목 파일을 기동 때 한 번 읽어 공유한다. 파일이 없거나 형식이 틀리면 서버가 뜨지 않는다. */
@Configuration(proxyBeanMethods = false)
public class InputItemsConfig {
  @Bean
  InputItemsFile inputItemsFile(ObjectMapper objectMapper) {
    return InputItemsFile.load(objectMapper);
  }
}
