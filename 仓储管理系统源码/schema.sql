-- =============================================================
-- 仓储管理系统（WMS）MySQL 8 建表脚本
-- 字符集：utf8mb4；时区：Asia/Shanghai
-- 使用方式：先创建数据库 wms，再执行本脚本；随后录入基础数据与初始账号
-- =============================================================

CREATE DATABASE IF NOT EXISTS `wms` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE `wms`;

-- ---------- 基础数据：商品档案 ----------
CREATE TABLE IF NOT EXISTS `sku` (
    `sku_id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '商品唯一标识',
    `sku_code`        VARCHAR(20) NOT NULL COMMENT '商品编码，唯一',
    `name`            VARCHAR(50) NOT NULL COMMENT '商品名称',
    `spec`            VARCHAR(50) DEFAULT NULL COMMENT '规格型号',
    `category`        VARCHAR(30) DEFAULT NULL COMMENT '商品品类',
    `unit`            VARCHAR(10) DEFAULT '个' COMMENT '计量单位',
    `safety_stock`    INT          NOT NULL DEFAULT 0 COMMENT '安全库存下限',
    `shelf_life_days` INT          NOT NULL DEFAULT 0 COMMENT '保质期（天，0 不管效期）',
    `status`          TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：1 启用 / 0 停用',
    PRIMARY KEY (`sku_id`),
    UNIQUE KEY `uk_sku_code` (`sku_code`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '商品档案表';

-- ---------- 仓库—库区—库位 ----------
CREATE TABLE IF NOT EXISTS `warehouse` (
    `id`      BIGINT       NOT NULL AUTO_INCREMENT,
    `code`    VARCHAR(20)  NOT NULL COMMENT '仓库编码',
    `name`    VARCHAR(50)  NOT NULL COMMENT '仓库名称',
    `address` VARCHAR(200) DEFAULT NULL COMMENT '仓库地址',
    `status`  TINYINT      NOT NULL DEFAULT 1,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_wh_code` (`code`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '仓库表';

CREATE TABLE IF NOT EXISTS `zone` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT,
    `warehouse_id` BIGINT     NOT NULL COMMENT '所属仓库',
    `code`        VARCHAR(20) NOT NULL COMMENT '库区编码',
    `name`        VARCHAR(50) NOT NULL COMMENT '库区名称',
    `zone_type`   VARCHAR(20) NOT NULL DEFAULT 'STORAGE' COMMENT '类型：STORAGE 存储区 / PICK 拣选区 / STAGING 暂存区',
    `capacity`    INT         NOT NULL DEFAULT 0 COMMENT '库区容量',
    `priority`    INT         NOT NULL DEFAULT 10 COMMENT '上架优先级',
    PRIMARY KEY (`id`),
    KEY `idx_zone_wh` (`warehouse_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '库区表';

CREATE TABLE IF NOT EXISTS `location` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `zone_id`    BIGINT      NOT NULL COMMENT '所属库区',
    `code`       VARCHAR(20) NOT NULL COMMENT '库位编码',
    `row_no`     INT         DEFAULT 1 COMMENT '排',
    `layer_no`   INT         DEFAULT 1 COMMENT '层',
    `capacity`   INT         NOT NULL DEFAULT 0 COMMENT '库位容量',
    `status`     TINYINT     NOT NULL DEFAULT 1,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_loc_code` (`code`),
    KEY `idx_loc_zone` (`zone_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '库位表';

-- ---------- 往来单位 ----------
CREATE TABLE IF NOT EXISTS `partner` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT,
    `code`         VARCHAR(20) NOT NULL COMMENT '单位编码',
    `name`         VARCHAR(80) NOT NULL COMMENT '单位名称',
    `partner_type` VARCHAR(20) NOT NULL COMMENT '类型：SUPPLIER 供应商 / CUSTOMER 客户',
    `contact`      VARCHAR(50) DEFAULT NULL COMMENT '联系人',
    `phone`        VARCHAR(20) DEFAULT NULL COMMENT '联系电话',
    PRIMARY KEY (`id`),
    KEY `idx_partner_type` (`partner_type`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '往来单位表';

-- ---------- 出入库单据 ----------
CREATE TABLE IF NOT EXISTS `inbound_order` (
    `id`                BIGINT      NOT NULL AUTO_INCREMENT,
    `order_no`          VARCHAR(30) NOT NULL COMMENT '入库单号',
    `order_type`        VARCHAR(20) NOT NULL COMMENT '类型：PURCHASE 采购入库 / INIT 期初入库 / RETURN 退货入库',
    `status`            VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT 草稿 / RECEIVED 已收货 / POSTED 已过账 / CANCELLED 已取消',
    `partner_id`       BIGINT      DEFAULT NULL COMMENT '供应商',
    `warehouse_id`      BIGINT      NOT NULL DEFAULT 1,
    `expect_arrive_time` DATETIME  DEFAULT NULL COMMENT '预计到货时间',
    `creator`           VARCHAR(50) DEFAULT NULL COMMENT '制单人',
    `remark`            VARCHAR(200) DEFAULT NULL COMMENT '备注',
    `created_at`        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_in_no` (`order_no`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '入库单表';

CREATE TABLE IF NOT EXISTS `outbound_order` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT,
    `order_no`         VARCHAR(30) NOT NULL COMMENT '出库单号',
    `order_type`       VARCHAR(20) NOT NULL COMMENT '类型：SALE 销售出库 / USE 领用出库',
    `status`           VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT 草稿 / ALLOCATED 已分配 / PICKED 已拣货 / CHECKED 已复核 / SHIPPED 已发货 / CANCELLED 已取消',
    `partner_id`       BIGINT      DEFAULT NULL COMMENT '客户',
    `warehouse_id`     BIGINT      NOT NULL DEFAULT 1,
    `require_ship_time` DATETIME   DEFAULT NULL COMMENT '要求发货时间',
    `creator`          VARCHAR(50) DEFAULT NULL COMMENT '制单人',
    `remark`           VARCHAR(200) DEFAULT NULL COMMENT '备注',
    `created_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_out_no` (`order_no`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '出库单表';

-- ---------- 单据明细（入库/出库共用） ----------
CREATE TABLE IF NOT EXISTS `order_item` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `order_type` VARCHAR(10) NOT NULL COMMENT 'IN 入库 / OUT 出库',
    `order_id`   BIGINT      NOT NULL COMMENT '关联单据 id',
    `line_no`    INT         NOT NULL COMMENT '行号',
    `sku_id`     BIGINT      NOT NULL COMMENT '商品',
    `plan_qty`   INT         NOT NULL DEFAULT 0 COMMENT '计划数量',
    `actual_qty` INT         NOT NULL DEFAULT 0 COMMENT '实收/实发数量',
    `batch_no`   VARCHAR(30) DEFAULT NULL COMMENT '批次号',
    `location_id` BIGINT     DEFAULT NULL COMMENT '作业库位',
    `item_status` VARCHAR(10) NOT NULL DEFAULT 'WAIT' COMMENT 'WAIT 待作业 / DONE 已完成',
    PRIMARY KEY (`id`),
    KEY `idx_item_order` (`order_type`, `order_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '单据明细表';

-- ---------- 库存台账 ----------
CREATE TABLE IF NOT EXISTS `stock` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT,
    `warehouse_id` BIGINT     NOT NULL,
    `location_id`  BIGINT      NOT NULL,
    `sku_id`       BIGINT      NOT NULL,
    `batch_no`     VARCHAR(30) DEFAULT NULL COMMENT '批次号',
    `qty`          INT         NOT NULL DEFAULT 0 COMMENT '账面数量',
    `frozen_qty`  INT         NOT NULL DEFAULT 0 COMMENT '锁定/冻结数量',
    `version`      INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    `created_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_stock_loc_sku_batch` (`location_id`, `sku_id`, `batch_no`),
    KEY `idx_stock_sku` (`sku_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '库存台账表';

-- ---------- 库存流水 ----------
CREATE TABLE IF NOT EXISTS `stock_transaction` (
    `id`          BIGINT      NOT NULL AUTO_INCREMENT,
    `txn_no`      VARCHAR(30) NOT NULL COMMENT '事务号',
    `txn_type`    VARCHAR(10) NOT NULL COMMENT '类型：INBOUND 入库 / OUTBOUND 出库 / MOVE 移位 / ADJUST 调整',
    `sku_id`      BIGINT      NOT NULL,
    `location_id` BIGINT      NOT NULL,
    `batch_no`    VARCHAR(30) DEFAULT NULL,
    `change_qty`  INT         NOT NULL COMMENT '变动数量（出库为负）',
    `before_qty`  INT         NOT NULL COMMENT '变动前数量',
    `after_qty`   INT         NOT NULL COMMENT '变动后数量',
    `biz_order_no` VARCHAR(30) DEFAULT NULL COMMENT '来源单据号',
    `operator`    VARCHAR(50) DEFAULT NULL COMMENT '操作人',
    `created_at`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_txn_no` (`txn_no`),
    KEY `idx_txn_sku` (`sku_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '库存流水表';

-- ---------- 盘点 ----------
CREATE TABLE IF NOT EXISTS `stocktake_order` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT,
    `stocktake_no` VARCHAR(30) NOT NULL COMMENT '盘点单号',
    `warehouse_id` BIGINT      NOT NULL,
    `zone_id`      BIGINT      DEFAULT NULL COMMENT '盘点库区，空为全仓',
    `status`       VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN 待录入 / COUNTING 录入中 / CONFIRMED 已确认',
    `diff_count`   INT         NOT NULL DEFAULT 0 COMMENT '差异条数',
    `creator`      VARCHAR(50) DEFAULT NULL,
    `created_at`   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_st_no` (`stocktake_no`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '盘点单表';

CREATE TABLE IF NOT EXISTS `stocktake_item` (
    `id`           BIGINT      NOT NULL AUTO_INCREMENT,
    `stocktake_id` BIGINT      NOT NULL,
    `stock_id`     BIGINT      NOT NULL,
    `sku_id`       BIGINT      NOT NULL,
    `location_id`  BIGINT      NOT NULL,
    `batch_no`     VARCHAR(30) DEFAULT NULL,
    `book_qty`     INT         NOT NULL COMMENT '账面数量',
    `actual_qty`   INT         DEFAULT NULL COMMENT '实盘数量',
    `diff_qty`     INT         NOT NULL DEFAULT 0 COMMENT '差异数量',
    `reason`       VARCHAR(200) DEFAULT NULL COMMENT '差异原因',
    PRIMARY KEY (`id`),
    KEY `idx_stitem_order` (`stocktake_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '盘点明细表';

-- ---------- 作业任务 ----------
CREATE TABLE IF NOT EXISTS `task` (
    `id`              BIGINT      NOT NULL AUTO_INCREMENT,
    `task_no`         VARCHAR(30) NOT NULL COMMENT '任务号',
    `task_type`       VARCHAR(20) NOT NULL COMMENT 'PUTAWAY 上架 / PICK 拣货 / MOVE 移位 / COUNT 盘点',
    `source_order_no` VARCHAR(30) DEFAULT NULL COMMENT '来源单据号',
    `item_id`         BIGINT      DEFAULT NULL,
    `sku_id`          BIGINT      NOT NULL,
    `from_location_id` BIGINT    DEFAULT NULL COMMENT '源库位',
    `to_location_id`   BIGINT    DEFAULT NULL COMMENT '目标库位',
    `batch_no`        VARCHAR(30) DEFAULT NULL,
    `qty`             INT         NOT NULL DEFAULT 0,
    `status`          VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待派工 / ASSIGNED 已派工 / DONE 已完成 / CANCELLED 已取消',
    `assignee`        VARCHAR(50) DEFAULT NULL COMMENT '执行人',
    `finished_at`     DATETIME    DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_no` (`task_no`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '作业任务表';

-- ---------- 用户与角色 ----------
CREATE TABLE IF NOT EXISTS `sys_role` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `role_code`  VARCHAR(30) NOT NULL COMMENT '角色编码：ROLE_ADMIN / ROLE_SUPERVISOR / ROLE_RECEIVER / ROLE_PICKER',
    `role_name`  VARCHAR(50) NOT NULL COMMENT '角色名称',
    `data_scope` VARCHAR(20) DEFAULT NULL COMMENT '数据范围',
    `remark`     VARCHAR(200) DEFAULT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '角色表';

CREATE TABLE IF NOT EXISTS `sys_user` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `username`   VARCHAR(30) NOT NULL COMMENT '登录账号',
    `password`   VARCHAR(64) NOT NULL COMMENT '密码（SHA-256）',
    `real_name`  VARCHAR(50) NOT NULL COMMENT '姓名',
    `status`     TINYINT     NOT NULL DEFAULT 1 COMMENT '1 启用 / 0 停用',
    `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '用户表';

CREATE TABLE IF NOT EXISTS `sys_user_role` (
    `id`      BIGINT NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL,
    `role_id` BIGINT NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_role` (`user_id`, `role_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '用户角色关联表';

-- ---------- 操作日志 ----------
CREATE TABLE IF NOT EXISTS `operation_log` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `username`   VARCHAR(30) NOT NULL COMMENT '操作人',
    `action`     VARCHAR(50) NOT NULL COMMENT '动作',
    `target`     VARCHAR(100) DEFAULT NULL COMMENT '操作对象',
    `detail`     VARCHAR(500) DEFAULT NULL COMMENT '详情',
    `ip`         VARCHAR(50) DEFAULT NULL COMMENT 'IP 地址',
    `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_log_user` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '操作日志表';

-- ---------- 幂等记录 ----------
CREATE TABLE IF NOT EXISTS `idempotent_record` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `request_id` VARCHAR(64) NOT NULL COMMENT '请求幂等号',
    `api_path`   VARCHAR(100) NOT NULL,
    `result`     TEXT DEFAULT NULL COMMENT '首次处理结果',
    `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_request_id` (`request_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT '幂等记录表';
