package com.group15.interbank;

import com.group15.interbank.domain.TransferStatus;
import com.group15.interbank.messaging.KafkaTopicsProperties;
import com.group15.interbank.service.QueryService;
import com.group15.interbank.service.view.Views.Verification;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.xml.transform.StringResult;
import org.springframework.xml.transform.StringSource;

import javax.xml.transform.Source;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.ws.test.server.RequestCreators.withPayload;
import static org.springframework.ws.test.server.ResponseMatchers.clientOrSenderFault;
import static org.springframework.ws.test.server.ResponseMatchers.noFault;
import static org.springframework.ws.test.server.ResponseMatchers.validPayload;
import static org.springframework.ws.test.server.ResponseMatchers.xpath;

/**
 * End-to-end: SOAP request -> service + Hibernate -> Kafka (embedded broker) -> receiving bank
 * consumer -> audit consumer -> verification via SOAP.
 */
@SpringBootTest(properties = {"app.recovery.interval=PT1H", "app.kafka.topics.partitions=1"})
@EmbeddedKafka(partitions = 1, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class TransferFlowIntegrationTest {

    private static final String NS = "http://group15.com/interbank";
    private static final Map<String, String> NAMESPACES = Map.of("ib", NS);

    private static final String BANK_A = "G15ABANK";
    private static final String BANK_B = "G15BBANK";
    private static final String ALI = "TR150001000000000000000001";
    private static final String ELIF = "TR150001000000000000000002";
    private static final String MEHMET = "TR150002000000000000000001";
    private static final String ZEYNEP = "TR150002000000000000000002";
    private static final String FROZEN = "TR150002000000000000000003";
    private static final String UNKNOWN = "TR150002000000000000000099";

    @Autowired
    private ApplicationContext context;
    @Autowired
    private QueryService query;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private EmbeddedKafkaBroker broker;
    @Autowired
    private KafkaTopicsProperties topics;

    private MockWebServiceClient client;

    @BeforeEach
    void setUp() {
        client = MockWebServiceClient.createClient(context);
    }

    // ------------------------------------------------------------------ happy path

    @Test
    void transferIsSettledByReceivingBankAndVerified() {
        BigDecimal aliBefore = balance(ALI);
        BigDecimal mehmetBefore = balance(MEHMET);

        String response = send(transfer(key(), ALI, MEHMET, BANK_B, "150.25", "TRY"));
        assertThat(response).containsPattern("status>PENDING<");
        UUID id = transactionId(response);

        await().atMost(Duration.ofSeconds(30)).until(() -> query.verify(id).verified());

        Verification v = query.verify(id);
        assertThat(v.transfer().status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(v.events()).extracting(e -> e.eventType())
                .containsExactlyInAnyOrder("TRANSFER_INITIATED", "TRANSFER_SETTLED");
        assertThat(balance(ALI)).isEqualByComparingTo(aliBefore.subtract(new BigDecimal("150.25")));
        assertThat(balance(MEHMET)).isEqualByComparingTo(mehmetBefore.add(new BigDecimal("150.25")));

        client.sendRequest(withPayload(source("<VerifyTransactionRequest xmlns=\"" + NS + "\"><transactionId>"
                        + id + "</transactionId></VerifyTransactionRequest>")))
                .andExpect(noFault())
                .andExpect(xpath("//ib:verified", NAMESPACES).evaluatesTo(true))
                .andExpect(xpath("count(//ib:event)", NAMESPACES).evaluatesTo(2));
    }

    // ------------------------------------------------------------------ asynchronous failures

    @Test
    void unknownDestinationAccountIsRejectedAndSenderRefunded() {
        BigDecimal elifBefore = balance(ELIF);

        UUID id = transactionId(send(transfer(key(), ELIF, UNKNOWN, BANK_B, "100.00", "TRY")));

        await().atMost(Duration.ofSeconds(30))
                .until(() -> query.verify(id).transfer().status() == TransferStatus.REJECTED);
        Verification v = query.verify(id);
        assertThat(v.verified()).isFalse();
        assertThat(v.transfer().failureReason()).contains("not found");
        assertThat(balance(ELIF)).isEqualByComparingTo(elifBefore);
    }

    @Test
    void frozenDestinationAccountIsRejected() {
        UUID id = transactionId(send(transfer(key(), MEHMET, FROZEN, BANK_B, "10.00", "TRY")));

        await().atMost(Duration.ofSeconds(30))
                .until(() -> query.verify(id).transfer().status() == TransferStatus.REJECTED);
        assertThat(query.verify(id).transfer().failureReason()).contains("frozen");
    }

    // ------------------------------------------------------------------ synchronous validation

    @Test
    void insufficientFundsReturnsClientFaultAndMovesNoMoney() {
        BigDecimal before = balance(ZEYNEP);

        client.sendRequest(withPayload(source(transfer(key(), ZEYNEP, ALI, BANK_A, "999999.00", "TRY"))))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//ib:code", NAMESPACES).evaluatesTo("INSUFFICIENT_FUNDS"));

        assertThat(balance(ZEYNEP)).isEqualByComparingTo(before);
    }

    @Test
    void schemaViolationIsRejectedBeforeReachingTheEndpoint() {
        client.sendRequest(withPayload(source(transfer(key(), ALI, MEHMET, BANK_B, "-5.00", "TRY"))))
                .andExpect(clientOrSenderFault());
        client.sendRequest(withPayload(source(transfer(key(), "not-an-iban", MEHMET, BANK_B, "5.00", "TRY"))))
                .andExpect(clientOrSenderFault());
    }

    @Test
    void currencyMismatchAndUnknownBankAreRejected() {
        client.sendRequest(withPayload(source(transfer(key(), ALI, MEHMET, BANK_B, "5.00", "EUR"))))
                .andExpect(xpath("//ib:code", NAMESPACES).evaluatesTo("CURRENCY_MISMATCH"));
        client.sendRequest(withPayload(source(transfer(key(), ALI, MEHMET, "NOSUCHBK", "5.00", "TRY"))))
                .andExpect(xpath("//ib:code", NAMESPACES).evaluatesTo("BANK_NOT_FOUND"));
    }

    @Test
    void replayedRequestIsIdempotent() {
        String key = key();
        BigDecimal before = balance(ALI);

        UUID first = transactionId(send(transfer(key, ALI, MEHMET, BANK_B, "7.00", "TRY")));
        UUID second = transactionId(send(transfer(key, ALI, MEHMET, BANK_B, "7.00", "TRY")));

        assertThat(second).isEqualTo(first);
        assertThat(balance(ALI)).isEqualByComparingTo(before.subtract(new BigDecimal("7.00")));

        client.sendRequest(withPayload(source(transfer(key, ALI, MEHMET, BANK_B, "8.00", "TRY"))))
                .andExpect(xpath("//ib:code", NAMESPACES).evaluatesTo("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void verifyingUnknownTransactionReturnsFault() {
        client.sendRequest(withPayload(source("<VerifyTransactionRequest xmlns=\"" + NS + "\"><transactionId>"
                        + UUID.randomUUID() + "</transactionId></VerifyTransactionRequest>")))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//ib:code", NAMESPACES).evaluatesTo("TRANSACTION_NOT_FOUND"));
    }

    @Test
    void queryOperationsReturnSchemaValidResponses() throws Exception {
        client.sendRequest(withPayload(source("<ListBanksRequest xmlns=\"" + NS + "\"/>")))
                .andExpect(validPayload(new ClassPathResource("xsd/interbank.xsd")))
                .andExpect(xpath("count(//ib:bank)", NAMESPACES).evaluatesTo(2));
        client.sendRequest(withPayload(source("<ListAccountsRequest xmlns=\"" + NS + "\"><bankCode>"
                        + BANK_B + "</bankCode></ListAccountsRequest>")))
                .andExpect(xpath("count(//ib:account)", NAMESPACES).evaluatesTo(3));
        client.sendRequest(withPayload(source("<GetAccountRequest xmlns=\"" + NS + "\"><iban>" + ALI
                        + "</iban></GetAccountRequest>")))
                .andExpect(xpath("//ib:ownerName", NAMESPACES).evaluatesTo("Ali Kaya"));
    }

    @Test
    void listTransactionsFiltersByIbanAndStatus() {
        UUID id = transactionId(send(transfer(key(), ELIF, MEHMET, BANK_B, "3.00", "TRY")));
        await().atMost(Duration.ofSeconds(30))
                .until(() -> query.verify(id).transfer().status() == TransferStatus.COMPLETED);

        client.sendRequest(withPayload(source("<ListTransactionsRequest xmlns=\"" + NS + "\"><iban>" + ELIF
                        + "</iban><status>COMPLETED</status><limit>50</limit></ListTransactionsRequest>")))
                .andExpect(noFault())
                .andExpect(xpath("count(//ib:transfer[ib:transactionId='" + id + "'])", NAMESPACES).evaluatesTo(1))
                .andExpect(xpath("count(//ib:transfer[ib:status!='COMPLETED'])", NAMESPACES).evaluatesTo(0))
                .andExpect(xpath("count(//ib:transfer[ib:fromIban!='" + ELIF + "' and ib:toIban!='" + ELIF + "'])",
                        NAMESPACES).evaluatesTo(0));
    }

    @Test
    void auditLogReturnsLatestKafkaEventsNewestFirstWithinLimit() {
        UUID id = transactionId(send(transfer(key(), ALI, MEHMET, BANK_B, "1.00", "TRY")));
        await().atMost(Duration.ofSeconds(30)).until(() -> query.verify(id).verified());

        client.sendRequest(withPayload(source("<GetAuditLogRequest xmlns=\"" + NS + "\"><limit>2</limit>"
                        + "</GetAuditLogRequest>")))
                .andExpect(noFault())
                .andExpect(xpath("count(//ib:event)", NAMESPACES).evaluatesTo(2))
                .andExpect(xpath("//ib:event[1]/ib:topic", NAMESPACES).exists());
    }

    @Test
    void limitAboveMaximumIsRejectedBySchema() {
        client.sendRequest(withPayload(source("<GetAuditLogRequest xmlns=\"" + NS + "\"><limit>101</limit>"
                        + "</GetAuditLogRequest>")))
                .andExpect(clientOrSenderFault());
    }

    // ------------------------------------------------------------------ messaging error handling

    @Test
    void malformedKafkaMessageIsSentToDeadLetterTopic() {
        String dlt = topics.initiated() + KafkaTopicsProperties.DLT_SUFFIX;
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(dlt));
            kafka.send(topics.initiated(), "poison", "not-json");

            AtomicReference<ConsumerRecord<String, String>> found = new AtomicReference<>();
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if ("not-json".equals(r.value())) {
                        found.set(r);
                    }
                });
                return found.get() != null;
            });
            assertThat(found.get().key()).isEqualTo("poison");
        }
    }

    // ------------------------------------------------------------------ helpers

    private BigDecimal balance(String iban) {
        return query.getAccount(iban).balance();
    }

    private static String key() {
        return "test-" + UUID.randomUUID();
    }

    private static String transfer(String key, String from, String to, String bank, String amount, String currency) {
        return """
                <InitiateTransferRequest xmlns="%s">
                  <idempotencyKey>%s</idempotencyKey>
                  <fromIban>%s</fromIban>
                  <toIban>%s</toIban>
                  <toBankCode>%s</toBankCode>
                  <amount>%s</amount>
                  <currency>%s</currency>
                  <description>integration test</description>
                </InitiateTransferRequest>""".formatted(NS, key, from, to, bank, amount, currency);
    }

    private static Source source(String xml) {
        return new StringSource(xml);
    }

    /** Sends a request that must succeed and returns the response payload as a string. */
    private String send(String xml) {
        AtomicReference<String> payload = new AtomicReference<>();
        client.sendRequest(withPayload(source(xml)))
                .andExpect(noFault())
                .andExpect((request, response) -> {
                    StringResult result = new StringResult();
                    try {
                        TransformerFactory.newInstance().newTransformer().transform(response.getPayloadSource(), result);
                    } catch (TransformerException e) {
                        throw new AssertionError("Could not read response payload", e);
                    }
                    payload.set(result.toString());
                });
        return payload.get();
    }

    private static UUID transactionId(String payload) {
        Matcher m = Pattern.compile("transactionId>([0-9a-f\\-]{36})<").matcher(payload);
        assertThat(m.find()).as("transactionId in %s", payload).isTrue();
        return UUID.fromString(m.group(1));
    }
}
