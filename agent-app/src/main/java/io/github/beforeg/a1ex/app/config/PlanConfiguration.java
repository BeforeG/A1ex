package io.github.beforeg.a1ex.app.config;

import io.github.beforeg.a1ex.infra.db.DatabaseMigrator;
import io.github.beforeg.a1ex.infra.plan.PlanRepository;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 计划持久化的 Bean 装配。 */
@Configuration(proxyBeanMethods = false)
public class PlanConfiguration {

    private static final Logger log = LoggerFactory.getLogger(PlanConfiguration.class);

    /** 计划仓储。创建时（迁移完成后）把上次执行到一半的计划标成挂起，避免重启后重复执行已完成的写操作。 */
    @Bean
    public PlanRepository planRepository(DataSource dataSource, DatabaseMigrator databaseMigrator) {
        PlanRepository repository = new PlanRepository(dataSource);
        int suspended = repository.markInterruptedOnStartup();
        if (suspended > 0) {
            log.info("计划恢复：{} 个未完成的计划已标记为挂起，可在对话页继续执行", suspended);
        }
        return repository;
    }
}
