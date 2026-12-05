package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.image.MessageImageRepository;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 聊天图片的 Bean 装配。 */
@Configuration(proxyBeanMethods = false)
public class ImageConfiguration {

    @Bean
    public MessageImageRepository messageImageRepository(
            DataSource dataSource, DatabaseMigrator databaseMigrator) {
        return new MessageImageRepository(dataSource);
    }
}
