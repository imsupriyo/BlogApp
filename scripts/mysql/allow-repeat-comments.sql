-- Run with the existing blog database selected. Hibernate generates the index name.
SELECT GROUP_CONCAT(CONCAT('DROP INDEX `', REPLACE(index_name, '`', '``'), '`') SEPARATOR ', ')
INTO @drop_indexes
FROM (
    SELECT index_name
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'comment'
      AND non_unique = 0
      AND index_name <> 'PRIMARY'
    GROUP BY index_name
    HAVING COUNT(*) = 2
       AND SUM(column_name = 'name') = 1
       AND SUM(column_name = 'email') = 1
) AS comment_name_email_indexes;

SET @migration_sql = IF(@drop_indexes IS NULL,
    'SELECT ''No comment name/email unique index found'' AS result',
    CONCAT('ALTER TABLE `comment` ', @drop_indexes));
PREPARE migration FROM @migration_sql;
EXECUTE migration;
DEALLOCATE PREPARE migration;
