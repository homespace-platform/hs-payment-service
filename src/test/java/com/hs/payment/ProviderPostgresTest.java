package com.hs.payment;

import com.hs.payment.service.EthPaymentChainClient;
import com.hs.payment.service.EthVndPriceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "HS_PROVIDER_TEST_URL",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/provider_test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.datasource.url=${HS_PROVIDER_TEST_URL}",
        "spring.datasource.username=postgres", "spring.datasource.password=local-test",
        "spring.jpa.hibernate.ddl-auto=create-drop", "PAYMENT_INTERNAL_SECRET=0123456789abcdef0123456789abcdef",
        "homespace.membership.sepay.merchant-id=test", "homespace.membership.sepay.secret-key=testing",
        "homespace.membership.sepay.checkout-url=https://example.invalid/pay",
        "homespace.membership.sepay.return-url=https://example.invalid/return",
        "homespace.membership.sepay.ipn-secret=secret-for-test",
        "homespace.eth-payment.recipient-address=0x2222222222222222222222222222222222222222",
        "homespace.eth-payment.quote-signer-private-key=1111111111111111111111111111111111111111111111111111111111111111"
})
class ProviderPostgresTest {
    @Value("${local.server.port}") int port;
    @MockitoBean EthPaymentChainClient chain;
    @MockitoBean EthVndPriceService prices;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> post(String path, Object body, String secret) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/internal/v1/" + path))
                .header("Content-Type","application/json").header("X-Payment-Secret", secret)
                .header("X-Secret-Key","secret-for-test")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, Object body) throws Exception {
        return post(path, body, "0123456789abcdef0123456789abcdef");
    }

    @Test
    void settlementBindsTransactionAndAllowsOnlyIdempotentForwardSteps() throws Exception {
        var cmd = new java.util.HashMap<String,Object>(Map.of("id","saga","orderId","order","provider","SEPAY",
                "transactionNo","tx","amountVnd",49000,"state","RESERVED"));
        assertEquals(401, post("settlements",cmd,"wrong").statusCode());
        assertEquals(200, post("settlements",cmd).statusCode());
        assertEquals(200, post("settlements",cmd).statusCode());
        cmd.put("id","other");
        assertEquals(409, post("settlements",cmd).statusCode());
        cmd.put("id","saga");
        cmd.put("amountVnd",100);
        assertEquals(409, post("settlements",cmd).statusCode());
        cmd.put("amountVnd",49000);
        cmd.put("state","REFUNDED");
        assertEquals(409, post("settlements",cmd).statusCode());
        for (var state : java.util.List.of("REFUND_REQUIRED","REFUNDED","REFUNDED")) {
            cmd.put("state",state);
            assertEquals(200,post("settlements",cmd).statusCode());
        }
        cmd.put("state","APPLIED");
        assertEquals(409, post("settlements",cmd).statusCode());
        cmd.put("transactionNo","tx2");
        cmd.put("id","saga2");
        cmd.put("state","RESERVED");
        assertEquals(200,post("settlements",cmd).statusCode());
        cmd.put("state","APPLIED");
        assertEquals(200,post("settlements",cmd).statusCode());
        cmd.put("state","REFUND_REQUIRED");
        assertEquals(409,post("settlements",cmd).statusCode());
    }

    @Test
    void rejectsUntrustedCallsAndSignsSepayForms() throws Exception {
        var checkout = Map.of("orderId","abc","amountVnd",49000,"description","Starter");
        assertEquals(401, post("sepay/checkout",checkout,"wrong").statusCode());
        assertEquals("true", post("sepay/authenticate",Map.of()).body());
        var form = post("sepay/checkout",checkout);
        assertEquals(200, form.statusCode());
        assertEquals("abc", json.readTree(form.body()).at("/formFields/order_invoice_number").asString());
    }

    @Test
    void walletOwnershipExpiryAndReplay() throws Exception {
        var wallet = Credentials.create("4".repeat(64));
        var challenge = post("eth/challenge", Map.of("wallet",wallet.getAddress(),"ownerId","one","orderId","order1"));
        assertEquals(200, challenge.statusCode());
        var data = json.readTree(challenge.body());
        var signed = Sign.signPrefixedMessage(data.get("message").asString().getBytes(StandardCharsets.UTF_8),
                wallet.getEcKeyPair());
        String signature = Numeric.toHexString(signed.getR()) + Numeric.toHexStringNoPrefix(signed.getS())
                + Numeric.toHexStringNoPrefix(signed.getV());
        var expires = Instant.now().plusSeconds(120);
        var req = new java.util.HashMap<String,Object>();
        req.put("challengeId",data.get("challengeId").asString());
        req.put("signature",signature);
        req.put("orderId","order1");
        req.put("ownerId","other");
        req.put("amountVnd",49000);
        req.put("expiresAt",expires);
        assertEquals(422, post("eth/quote",req).statusCode());
        req.put("ownerId","one");
        when(chain.contractAddress()).thenReturn("0x"+"5".repeat(40));
        when(prices.currentPrice(any())).thenReturn(new EthVndPriceService.Price(BigDecimal.valueOf(75000000),Instant.now()));
        var issued = post("eth/quote",req);
        assertEquals(200, issued.statusCode());
        var quote = json.readTree(issued.body());
        assertEquals("order1",quote.get("orderId").asString());
        assertEquals(expires,Instant.parse(quote.get("expiresAt").asString()));
        assertEquals(132,quote.get("signature").asString().length());
        assertEquals(422, post("eth/quote",req).statusCode());
        verify(prices,times(1)).currentPrice(any());
    }
}
