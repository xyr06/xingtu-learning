package com.a3.multi_agent_backend;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@MapperScan("com.a3.multi_agent_backend.mapper")

@SpringBootApplication
public class MultiAgentBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(MultiAgentBackendApplication.class, args);
	}

}
