package dev.yggdrasil.backend.infrastructure.persistence.sqlite;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.yggdrasil.backend.infrastructure.configuration.YggdrasilProperties;
import dev.yggdrasil.backend.infrastructure.configuration.properties.SqliteDatabaseProperties;
import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Activated when {@code yggdrasil.storage.database=SQLITE} (default).
 * Configures SQLite WAL connection pooling and runs Liquibase changelogs deterministically
 * before any repository bean is initialized.
 */
@Configuration
@ConditionalOnProperty(prefix = "yggdrasil.storage", name = "database", havingValue = "SQLITE", matchIfMissing = true)
public class SqliteDatabaseConfiguration {

    private static final Logger LOGGER = LoggerFactory.getLogger(SqliteDatabaseConfiguration.class);
    private static final String MASTER_CHANGELOG = "classpath:db/changelog/db.changelog-master.yaml";

    @Bean(destroyMethod = "close")
    public HikariDataSource sqliteDataSource(YggdrasilProperties properties, ResourceLoader resourceLoader) {
        SqliteDatabaseProperties sqliteProps = properties.database().sqlite();
        String dbPath = sqliteProps.path();

        if (!":memory:".equals(dbPath) && !dbPath.startsWith("file:")) {
            ensureParentDirectoryExists(Path.of(dbPath));
        }

        String jdbcUrl;
        if (":memory:".equals(dbPath)) {
            jdbcUrl = "jdbc:sqlite::memory:";
        } else {
            String separator = dbPath.contains("?") ? "&" : "?";
            jdbcUrl = "jdbc:sqlite:" + dbPath
                + separator + "journal_mode=WAL"
                + "&synchronous=NORMAL"
                + "&busy_timeout=" + sqliteProps.busyTimeoutMillis()
                + "&foreign_keys=ON"
                + "&temp_store=MEMORY";
        }

        HikariConfig config = new HikariConfig();
        config.setPoolName("yggdrasil-sqlite-db");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl(jdbcUrl);
        config.setMaximumPoolSize(sqliteProps.maxPoolSize());
        config.setMinimumIdle(1);

        HikariDataSource dataSource = new HikariDataSource(config);
        runLiquibaseMigrations(dataSource, resourceLoader);
        repairMandatorsTemporaryForeignKeys(dataSource);
        return dataSource;
    }

    @Bean
    public JdbcTemplate sqliteJdbcTemplate(DataSource sqliteDataSource) {
        return new JdbcTemplate(sqliteDataSource);
    }

    @Bean
    public JdbcClient sqliteJdbcClient(DataSource sqliteDataSource) {
        return JdbcClient.create(sqliteDataSource);
    }

    @Bean
    public PlatformTransactionManager transactionManager(DataSource sqliteDataSource) {
        return new DataSourceTransactionManager(sqliteDataSource);
    }

    private void runLiquibaseMigrations(DataSource dataSource, ResourceLoader resourceLoader) {
        SpringLiquibase liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setResourceLoader(resourceLoader);
        liquibase.setChangeLog(MASTER_CHANGELOG);
        liquibase.setShouldRun(true);
        try {
            liquibase.afterPropertiesSet();
        } catch (LiquibaseException ex) {
            throw new IllegalStateException("Failed to execute Liquibase migrations for SQLite", ex);
        }
    }

    /**
     * Repairs SQLite child tables whose foreign key was rewritten to {@code mandators_temporary}
     * by earlier Liquibase {@code addColumn} table-recreation on SQLite 3.26+.
     */
    private void repairMandatorsTemporaryForeignKeys(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            List<String[]> affectedTables = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery(
                "SELECT name, sql FROM sqlite_master WHERE type = 'table' AND sql LIKE '%mandators_temporary%'"
            )) {
                while (rs.next()) {
                    affectedTables.add(new String[] { rs.getString("name"), rs.getString("sql") });
                }
            }
            if (affectedTables.isEmpty()) {
                return;
            }

            statement.execute("PRAGMA foreign_keys = OFF");
            statement.execute("PRAGMA legacy_alter_table = ON");
            try {
                for (String[] tableInfo : affectedTables) {
                    String tableName = tableInfo[0];
                    String originalSql = tableInfo[1];
                    String repairedSql = originalSql
                        .replace("\"mandators_temporary\"", "mandators")
                        .replace("`mandators_temporary`", "mandators")
                        .replace("mandators_temporary", "mandators");

                    List<String> indexSqls = new ArrayList<>();
                    try (ResultSet idxRs = statement.executeQuery(
                        "SELECT sql FROM sqlite_master WHERE type = 'index' AND tbl_name = '" + tableName + "' AND sql IS NOT NULL"
                    )) {
                        while (idxRs.next()) {
                            indexSqls.add(idxRs.getString("sql"));
                        }
                    }

                    String backupName = tableName + "_fk_backup";
                    statement.execute("ALTER TABLE " + tableName + " RENAME TO " + backupName);
                    statement.execute(repairedSql);
                    statement.execute("INSERT INTO " + tableName + " SELECT * FROM " + backupName);
                    statement.execute("DROP TABLE " + backupName);
                    for (String idxSql : indexSqls) {
                        statement.execute(idxSql);
                    }
                    LOGGER.info("Repaired SQLite foreign key reference on table '{}'.", tableName);
                }
            } finally {
                statement.execute("PRAGMA legacy_alter_table = OFF");
                statement.execute("PRAGMA foreign_keys = ON");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to repair SQLite foreign key references", ex);
        }
    }

    private void ensureParentDirectoryExists(Path filePath) {
        Path parent = filePath.toAbsolutePath().getParent();
        if (parent != null && !Files.exists(parent)) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to create SQLite database directory: " + parent, e);
            }
        }
    }
}
