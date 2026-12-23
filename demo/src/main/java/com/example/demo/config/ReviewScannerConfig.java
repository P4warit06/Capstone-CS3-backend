package com.example.demo.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** SCRUM-295: AI Scanner — HTTP client ของ Typhoon + thread pool แยก + retry job */
@Slf4j
@Configuration
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties(TyphoonProperties.class)
public class ReviewScannerConfig {

    public static final String EXECUTOR = "reviewScannerExecutor";

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    // RestClient แยกเฉพาะ Typhoon — timeout ชัดเจน ไม่ให้ thread ค้าง
    // read timeout default 60s: วัดจริงกับ Typhoon free API (ธ.ค. 2026) ตอบช้า 15-31 วินาทีต่อครั้ง
    // ปรับได้ด้วย env TYPHOON_READ_TIMEOUT (เช่น PT90S)
    @Bean
    public RestClient typhoonRestClient(TyphoonProperties properties,
                                        @Value("${typhoon.read-timeout:PT60S}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    // SCRUM-298: pool จำกัดขนาด — queue เต็มให้ทิ้งงาน (log) ไม่ให้ POST พัง; retry job มาเก็บตกภายหลัง
    @Bean(name = EXECUTOR)
    public ThreadPoolTaskExecutor reviewScannerExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("review-scanner-");
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("review scanner queue full — task dropped, retry job will pick it up later"));
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}
