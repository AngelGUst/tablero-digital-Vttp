package com.tuorg.vtt;

import org.springframework.boot.SpringApplication;

public class TestVttApplication {

	public static void main(String[] args) {
		SpringApplication.from(VttApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
