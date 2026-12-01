package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.infra.memory.MemoryRepository;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 长期记忆相关的 Bean 装配（提取服务由组件扫描装配）。 */
@Configuration(proxyBeanMethods = false)
public class MemoryConfiguration {

    @Bean
    public MemoryRepository memoryRepository(DataSource dataSource) {
        return new MemoryRepository(dataSource);
    }
}
