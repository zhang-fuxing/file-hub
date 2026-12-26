package cn.com.zhangfuxing.filehub.db;

import java.util.Locale;

/**
 * 元数据库类型。一套 SQL 尽量同时兼容 SQLite 与 PostgreSQL，方言差异集中在这里。
 */
public enum DatabaseType {

    SQLITE,
    POSTGRESQL;

    public static DatabaseType from(String value) {
        if (value == null || value.isBlank()) {
            return SQLITE;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "sqlite", "sqlite3" -> SQLITE;
            case "postgresql", "postgres", "pg" -> POSTGRESQL;
            default -> throw new IllegalStateException(
                    "file-hub.database.type 仅支持 sqlite、postgresql，当前值: " + value);
        };
    }

    public boolean isPostgres() {
        return this == POSTGRESQL;
    }

    public String driverClassName() {
        return isPostgres() ? "org.postgresql.Driver" : "org.sqlite.JDBC";
    }

    /** 自增主键列定义（仅用于整型代理主键）。 */
    public String identityPrimaryKey() {
        return isPostgres() ? "BIGSERIAL PRIMARY KEY" : "INTEGER PRIMARY KEY AUTOINCREMENT";
    }

    /** 生成带自增主键的 INSERT 语句（PostgreSQL 需要 RETURNING id）。 */
    public String insertReturningId(String insertSql) {
        return isPostgres() ? insertSql + " RETURNING id" : insertSql;
    }
}
