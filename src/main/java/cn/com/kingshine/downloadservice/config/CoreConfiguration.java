package cn.com.kingshine.downloadservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class CoreConfiguration {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}