package cn.com.zhangfuxing.filehub.db;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import javax.sql.DataSource;
import java.sql.PreparedStatement;
import java.sql.Statement;

/**
 * 统一元数据库访问入口：持有连接池与 JdbcTemplate，并封装 SQLite / PostgreSQL 的少量方言差异。
 */
public class MetadataDatabase implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbcTemplate;
    private final DatabaseType type;

    public MetadataDatabase(HikariDataSource dataSource, DatabaseType type) {
        this.dataSource = dataSource;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.type = type;
    }

    public DataSource dataSource() {
        return dataSource;
    }

    public JdbcTemplate jdbcTemplate() {
        return jdbcTemplate;
    }

    public DatabaseType type() {
        return type;
    }

    /**
     * 执行 INSERT 并返回自增主键 id。SQLite 用 JDBC generated keys，PostgreSQL 用 RETURNING id。
     * sql 中占位符数量需与 args 一致，且不含 RETURNING 子句。
     */
    public long insertReturningId(String sql, Object... args) {
        if (type.isPostgres()) {
            Long id = jdbcTemplate.queryForObject(type.insertReturningId(sql), Long.class, args);
            return id == null ? 0L : id;
        }
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key != null) {
            return key.longValue();
        }
        Long id = jdbcTemplate.queryForObject("SELECT last_insert_rowid()", Long.class);
        return id == null ? 0L : id;
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
