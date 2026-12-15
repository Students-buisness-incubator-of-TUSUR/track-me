package net.trackme.sso.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@Tag(name = "Контроллер управления WEB клиентом")
public class WebClientController {

  private final String clientGatewayUri;

  public WebClientController(
      @Value("${BACKEND_URI:http://localhost:8081}") String clientGatewayUri) {
    this.clientGatewayUri = StringUtils.trimTrailingCharacter(clientGatewayUri, '/');
  }

  @GetMapping("/client/**")
  @Operation(description = "Endpoint получения WEB клиента (SPA приложение)")
  public String index() {
    return "index";
  }

  @GetMapping(value = "/client/config.js", produces = "application/javascript")
  @ResponseBody
  @Operation(description = "Runtime-конфигурация SSO SPA (адрес gateway)")
  public ResponseEntity<String> clientConfig() {
    String body = "window._env_ = { REACT_APP_CLIENT_GATEWAY_URI: \""
        + escapeJsString(clientGatewayUri) + "\" };";
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.parseMediaType("application/javascript"))
        .body(body);
  }

  private static String escapeJsString(String value) {
    return value.replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("<", "\\u003C")
        .replace(">", "\\u003E")
        .replace("\n", "\\n")
        .replace("\r", "\\r");
  }
}
