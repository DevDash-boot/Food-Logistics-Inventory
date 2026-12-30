package com.foodlogistics.subscription.portone;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PortOneRestClientGatewayTest {

    @Test
    void 발급되지_않은_빌링키는_INVALID_STATE다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/billing-keys/key-1"))
                .andRespond(withSuccess("{\"status\":\"DELETED\"}", MediaType.APPLICATION_JSON));
        var gateway = new PortOneRestClientGateway(builder.build(), null);

        assertThatThrownBy(() -> gateway.getBillingKeyDetails("key-1"))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        org.assertj.core.api.Assertions.assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.INVALID_STATE));
    }
}
