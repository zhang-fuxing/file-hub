package cn.com.zhangfuxing.filehub.auth;

import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AuthConfiguration {

    @Bean(destroyMethod = "")
    @ConditionalOnProperty(prefix = "file-hub.auth", name = "enabled", havingValue = "true")
    public AuthStore authStore(MetadataDatabase metadataDatabase) {
        return new AuthStore(metadataDatabase);
    }
}
