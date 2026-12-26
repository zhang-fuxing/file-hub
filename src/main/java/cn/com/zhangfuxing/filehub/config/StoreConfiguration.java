package cn.com.zhangfuxing.filehub.config;

import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import cn.com.zhangfuxing.filehub.store.DownloadLinkStore;
import cn.com.zhangfuxing.filehub.store.JdbcDownloadLinkStore;
import cn.com.zhangfuxing.filehub.store.RedisDownloadLinkStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 根据 file-hub.store.type 装配下载链接存储：
 * redis 使用 Redis；default（旧值 sqlite/h2 兼容）统一使用元数据库（MetadataDatabase）中的 download_link 表。
 */
@Configuration(proxyBeanMethods = false)
public class StoreConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "file-hub.store", name = "type", havingValue = "redis")
    DownloadLinkStore redisDownloadLinkStore(StringRedisTemplate redisTemplate, FileHubProperties properties) {
        return new RedisDownloadLinkStore(redisTemplate, properties.getStore().getRedis().getKeyPrefix());
    }

    /**
     * default（以及兼容旧值 sqlite/h2）：下载链接与认证、收藏等数据一起落在统一元数据库。
     */
    @Configuration(proxyBeanMethods = false)
    @Conditional(DefaultStoreCondition.class)
    static class DefaultStoreConfiguration {

        @Bean
        DownloadLinkStore defaultDownloadLinkStore(MetadataDatabase metadataDatabase) {
            return new JdbcDownloadLinkStore(metadataDatabase.dataSource());
        }
    }

    /**
     * 除 redis 以外的一切受支持的 store.type 值（default、sqlite、h2）都走元数据库；
     * 合法性由 StartupConfigValidator 负责。
     */
    static class DefaultStoreCondition implements org.springframework.context.annotation.Condition {

        @Override
        public boolean matches(org.springframework.context.annotation.ConditionContext context,
                               org.springframework.core.type.AnnotatedTypeMetadata metadata) {
            String type = context.getEnvironment().getProperty("file-hub.store.type");
            return !"redis".equalsIgnoreCase(type == null ? "" : type.trim());
        }
    }
}
