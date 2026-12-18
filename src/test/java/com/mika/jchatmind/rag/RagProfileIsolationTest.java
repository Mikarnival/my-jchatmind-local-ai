package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import javax.sql.DataSource;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RagProfileIsolationTest {
    @Autowired
    ApplicationContext context;

    @Test
    void defaultChatContextDoesNotRequirePostgres() {
        assertTrue(context.getBeansOfType(DataSource.class).isEmpty());
        assertTrue(context.getBeansOfType(PgVectorRepository.class).isEmpty());
        assertTrue(context.getBeansOfType(RagService.class).isEmpty());
        assertNotNull(context.getBean(EmbeddingService.class));
        assertNotNull(context.getBean(com.mika.jchatmind.billing.BillingAgent.class));
    }
}
