package com.a3.multi_agent_backend.agent.material;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 资料索引专用线程池：与识题解析分开，避免长文档索引挤占题集导入。
 * 纯文本抽取不调用外部供应商，单个任务只受文件大小和片段上限约束。
 */
@Configuration
public class AgentMaterialIndexExecutorConfig {

    @Bean(name = "agentMaterialIndexExecutor")
    public Executor agentMaterialIndexExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("material-index-");
        executor.initialize();
        return executor;
    }
}
