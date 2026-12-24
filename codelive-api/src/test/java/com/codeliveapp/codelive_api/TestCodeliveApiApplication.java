package com.codeliveapp.codelive_api;

import org.springframework.boot.SpringApplication;

public class TestCodeliveApiApplication {

	public static void main(String[] args) {
		SpringApplication.from(CodeliveApiApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
