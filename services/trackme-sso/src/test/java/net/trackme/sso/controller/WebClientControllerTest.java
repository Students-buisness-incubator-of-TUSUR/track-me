package net.trackme.sso.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

class WebClientControllerTest {

  @Test
  void returnsRuntimeGatewayConfigWithoutCache() {
    var controller = new WebClientController("https://trackme.example/");
    ResponseEntity<String> response = controller.clientConfig();

    assertEquals(
        MediaType.parseMediaType("application/javascript"),
        response.getHeaders().getContentType());
    assertEquals("no-store", response.getHeaders().getCacheControl());
    assertEquals("window._env_ = { REACT_APP_CLIENT_GATEWAY_URI: \"https://trackme.example\" };",
        response.getBody());
  }

  @Test
  void escapesGatewayUriForJavaScriptString() {
    var controller = new WebClientController("https://trackme.example/\";</script>");
    assertEquals("window._env_ = { REACT_APP_CLIENT_GATEWAY_URI: "
        + "\"https://trackme.example/\\\";\\u003C/script\\u003E\" };",
        controller.clientConfig().getBody());
  }

  @Test
  void returnsEmptyRuntimeGatewayWhenBackendUriIsMissing() {
    var controller = new WebClientController("");
    assertEquals("window._env_ = { REACT_APP_CLIENT_GATEWAY_URI: \"\" };",
        controller.clientConfig().getBody());
  }
}
