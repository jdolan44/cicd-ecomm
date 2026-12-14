package com.fantastic.inventory;

import com.fantastic.inventory.entity.Product;
import com.fantastic.inventory.grpc.ProductServiceGrpc;
import com.fantastic.inventory.grpc.UpdateProductRequest;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.grpc.server.autoconfigure.GrpcServerAutoConfiguration;
import org.springframework.boot.grpc.server.autoconfigure.security.GrpcServerSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = ProductController.class, properties = {
        "spring.grpc.server.inprocess.name=inventory-auth-test",
        "spring.grpc.server.port=0"
})
@EnableWebSecurity
@EnableConfigurationProperties(OAuth2ResourceServerProperties.class)
@Import({InventorySecurityConfiguration.class, ProductGrpcService.class})
@ImportAutoConfiguration({
        GrpcServerAutoConfiguration.class, GrpcServerSecurityAutoConfiguration.class, SslAutoConfiguration.class
})
class ProductAuthorizationTest {
    private static final String PRODUCTS = "/api/v1/products";
    private static final String PRODUCT = """
            {"name":"Keyboard","category":"ELECTRONICS","description":"Wired",
             "unitPrice":100.00,"stockQuantity":10,"discontinued":false}
            """;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private OAuth2ResourceServerProperties resourceServer;
    @MockitoBean
    private ProductService products;
    @MockitoBean
    private JwtDecoder decoder;

    @BeforeEach
    void tokens() {
        when(decoder.decode("admin-token")).thenReturn(token("admin-token")
                .claim("realm_access", Map.of("roles", List.of("user", "admin"))).build());
        when(decoder.decode("customer-token")).thenReturn(token("customer-token")
                .claim("realm_access", Map.of("roles", List.of("user"))).build());
        when(decoder.decode("legacy-admin-token")).thenReturn(token("legacy-admin-token")
                .claim("role", "admin").build());
        when(decoder.decode("no-role-token")).thenReturn(token("no-role-token").build());
        when(decoder.decode("invalid-token")).thenThrow(new BadJwtException("Invalid token"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "create product, POST, /api/v1/products, 201",
            "delete product, DELETE, /api/v1/products/1, 204",
            "change product name, PUT, /api/v1/products/1, 200",
            "change price, PUT, /api/v1/products/1, 200",
            "change stock, PUT, /api/v1/products/1, 200"
    })
    void onlyAdminCanWrite(String operation, HttpMethod method, String path, int successStatus) throws Exception {
        String body = switch (operation) {
            case "change product name" -> PRODUCT.replace("Keyboard", "Renamed keyboard");
            case "change price" -> PRODUCT.replace("100.00", "120.00");
            case "change stock" -> PRODUCT.replace("10,", "15,");
            default -> PRODUCT;
        };

        mvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
        mvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer customer-token"))
                .andExpect(status().isForbidden());
        mvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer no-role-token"))
                .andExpect(status().isForbidden());
        mvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer legacy-admin-token"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(products);

        when(products.createProduct(any(Product.class))).thenAnswer(call -> call.getArgument(0));
        when(products.updateProduct(eq(1L), any(Product.class))).thenAnswer(call -> call.getArgument(1));
        mvc.perform(request(method, path).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(status().is(successStatus));
    }

    @Test
    void productReadsArePublic() throws Exception {
        mvc.perform(get(PRODUCTS)).andExpect(status().isOk());
    }

    @Test
    void resourceServerUsesInventoryAudienceAndLocalKeycloakIssuer() {
        assertEquals(List.of("inventory-service"), resourceServer.getJwt().getAudiences());
        assertEquals("http://localhost:8084/realms/shop-local", resourceServer.getJwt().getIssuerUri());
    }

    @Test
    void grpcUpdatesRequireAdmin() {
        var channel = InProcessChannelBuilder.forName("inventory-auth-test").directExecutor().build();
        try {
            var stub = ProductServiceGrpc.newBlockingStub(channel);
            var update = UpdateProductRequest.newBuilder().setId(1).setStockQuantity(15).build();

            assertEquals(Status.Code.UNAUTHENTICATED, assertThrows(StatusRuntimeException.class,
                    () -> stub.updateProduct(update)).getStatus().getCode());
            assertEquals(Status.Code.PERMISSION_DENIED, assertThrows(StatusRuntimeException.class,
                    () -> withToken(stub, "customer-token").updateProduct(update)).getStatus().getCode());
            verifyNoInteractions(products);

            var updated = spy(new Product("Keyboard", "ELECTRONICS", "Wired", BigDecimal.TEN, 15));
            when(updated.getId()).thenReturn(1L);
            when(products.updateProductFromCurrent(eq(1L), any())).thenReturn(updated);
            assertEquals(15, withToken(stub, "admin-token").updateProduct(update).getStockQuantity());
        } finally {
            channel.shutdownNow();
        }
    }

    private static ProductServiceGrpc.ProductServiceBlockingStub withToken(
            ProductServiceGrpc.ProductServiceBlockingStub stub, String value) {
        Metadata headers = new Metadata();
        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + value);
        return stub.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }

    private static Jwt.Builder token(String value) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("test-user");
    }
}
