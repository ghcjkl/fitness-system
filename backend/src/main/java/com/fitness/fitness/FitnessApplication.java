package com.fitness.fitness;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 *  启动入口
 */
@SpringBootApplication

@MapperScan("com.fitness.fitness.mapper")
public class FitnessApplication {
	public static void main(String[] args) {
		SpringApplication.run(FitnessApplication.class, args);
	}
}