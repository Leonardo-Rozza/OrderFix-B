package com.leonardorozza.mvgrreparacionesbackend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.support.JdbcTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class MvgrReparacionesBackendApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void normalApplicationDoesNotRegisterExtraJdbcTransactionManagers() {
        assertThat(context.getBeansOfType(DataSourceTransactionManager.class)).isEmpty();
        assertThat(context.getBeansOfType(JdbcTransactionManager.class)).isEmpty();
    }

}
