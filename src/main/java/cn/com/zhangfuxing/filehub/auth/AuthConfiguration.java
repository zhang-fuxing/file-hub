package cn.com.zhangfuxing.filehub.auth;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration
public class AuthConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "file-hub.auth", name = "enabled", havingValue = "true")
    public AuthStore authStore(FileHubProperties properties) {
        Path dbFile = Path.of(properties.getAuth().getDbPath().trim()).toAbsolutePath().normalize();
        return new AuthStore(dbFile);
    }
}