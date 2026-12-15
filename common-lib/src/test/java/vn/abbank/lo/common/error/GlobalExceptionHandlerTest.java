package vn.abbank.lo.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

@Tag("BR-02")
class GlobalExceptionHandlerTest {

  record Body(@Min(value = 10, message = "phải từ 10") int amount) {}

  @RestController
  static class Probe {
    @GetMapping("/boom")
    String boom() {
      throw new IllegalStateException("secret internal detail jdbc:postgresql://db/loan");
    }

    @GetMapping("/conflict")
    String conflict() {
      throw new ApiException(HttpStatus.CONFLICT, "ACTIVE_LOAN_EXISTS", "Bạn đã có hồ sơ đang xử lý");
    }

    @PostMapping("/validate")
    String validate(@Valid @RequestBody Body body) {
      return "ok";
    }
  }

  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    MDC.put("traceId", "0af7651916cd43dd8448eb211c80319c");
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    mvc = MockMvcBuilders.standaloneSetup(new Probe())
        .setControllerAdvice(new GlobalExceptionHandler())
        .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
        .build();
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
  }

  @Test
  void unexpectedErrorNeverLeaksDetailsOrStackTrace() throws Exception {
    String body = mvc.perform(get("/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.traceId").value("0af7651916cd43dd8448eb211c80319c"))
        .andExpect(jsonPath("$.timestamp").exists())
        .andReturn().getResponse().getContentAsString();
    assertThat(body).doesNotContain("secret internal detail").doesNotContain("jdbc:").doesNotContain("stackTrace")
        .doesNotContain("at vn.abbank").doesNotContain("Exception");
  }

  @Test
  void businessErrorKeepsItsCodeAndSafeMessage() throws Exception {
    mvc.perform(get("/conflict"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACTIVE_LOAN_EXISTS"))
        .andExpect(jsonPath("$.message").value("Bạn đã có hồ sơ đang xử lý"));
  }

  @Test
  void validationErrorNamesTheWrongField() throws Exception {
    mvc.perform(post("/validate").contentType(MediaType.APPLICATION_JSON).content("{\"amount\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"));
  }
}
