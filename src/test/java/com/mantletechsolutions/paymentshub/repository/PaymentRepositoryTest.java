package com.mantletechsolutions.paymentshub.repository;

import com.mantletechsolutions.paymentshub.model.Payment;
import com.mantletechsolutions.paymentshub.model.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import com.mantletechsolutions.paymentshub.TestcontainersConfiguration;


import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PaymentRepositoryTest {

    @Autowired
    private PaymentRepository paymentRepository;

    private Payment newPayment(String idempotencyKey, String amount) {
        return new Payment(idempotencyKey, "GB29NWBK60161331926819", "GB94BARC10201530093459",
                "Acme Ltd", new BigDecimal(amount), "GBP", "INV-001");
    }

    @Test
    void saveAndFind() {
        paymentRepository.saveAndFlush(newPayment("key-1", "100.00"));

        Optional<Payment> found = paymentRepository.findByIdempotencyKey("key-1");

        assertThat(found).isPresent();
        Payment payment = found.get();
        assertThat(payment.getId()).isNotNull();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(payment.getAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    void duplicateIdempotencyKey() {
        paymentRepository.saveAndFlush(newPayment("dup-key", "10.00"));

        assertThatThrownBy(() -> paymentRepository.saveAndFlush(newPayment("dup-key", "20.00")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-10.00"})
    void zeroOrNegativeAmount(String amount) {
        assertThatThrownBy(() -> paymentRepository.saveAndFlush(newPayment("key-" + amount, amount)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void versionAndTimestamps() {
        Payment saved = paymentRepository.saveAndFlush(newPayment("key-2", "50.00"));

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getVersion()).isZero();
    }
}