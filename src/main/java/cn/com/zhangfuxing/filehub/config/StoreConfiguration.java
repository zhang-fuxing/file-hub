package cn.com.zhangfuxing.filehub.config;

import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import cn.com.zhangfuxing.filehub.store.DownloadLinkStore;
import cn.com.zhangfuxing.filehub.store.JdbcDownloadLinkStore;
import cn.com.zhangfuxing.filehub.store.RedisDownloadLinkStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 根据 file-hub.store.type 装配下载链接存储：
 * redis 使用 Redis；sqlite / h2 统一使用元数据库（MetadataDatabase）中的 download_link 表。
 */
@Configuration(proxyBeanMethods = false)
public class StoreConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "file-hub.store", name = "type", havingValue = "redis")
    DownloadLinkStore redisDownloadLinkStore(StringRedisTemplate redisTemplate, FileHubProperties properties) {
        return new RedisDownloadLinkStore(redisTemplate, properties.getStore().getRedis().getKeyPrefix());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "file-hub.store", name = "type", havingValue = "sqlite")
    static class SqliteStoreConfiguration {

        @Bean
        DownloadLinkStore sqliteDownloadLinkStore(MetadataDatabase metadataDatabase) {
            return new JdbcDownloadLinkStore(metadataDatabase.dataSource());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "file-hub.store", name = "type", havingValue = "h2")
    static class H2StoreConfiguration {

        @Bean
        DownloadLinkStore h2DownloadLinkStore(MetadataDatabase metadataDatabase) {
            return new JdbcDownloadLinkStore(metadataDatabase.dataSource());
        }
    }
}
