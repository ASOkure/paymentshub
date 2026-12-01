package com.mantletechsolutions.paymentshub;

import org.springframework.boot.SpringApplication;

public class TestPaymentshubApplication {

	public static void main(String[] args) {
		SpringApplication.from(PaymentshubApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
