-- Era a V8, número que já pertencia a V8__ADD_NUMERO_DIA_PEDIDO (o Flyway não aceita versões repetidas).
-- O ADD só roda se a coluna não existir: alguns bancos já a criaram quando este arquivo era a V8.
SET @tem_nota_fiscal = (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'comissao' AND COLUMN_NAME = 'nota_fiscal_vendedor'
);
SET @sql_add = IF(@tem_nota_fiscal = 0, 'ALTER TABLE comissao ADD COLUMN nota_fiscal_vendedor VARCHAR(100) NULL', 'SELECT 1');
PREPARE stmt_add FROM @sql_add;
EXECUTE stmt_add;
DEALLOCATE PREPARE stmt_add;
