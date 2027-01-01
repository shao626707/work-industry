package com.qit.wms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 仓储管理系统（WMS）启动类。
 * 7 个业务模块：M-01 基础数据、M-02 入库、M-03 出库、M-04 库存、
 * M-05 作业任务、M-06 报表看板、M-07 系统管理。
 */
@SpringBootApplication
public class WmsApplication {

    public static void main(String[] args) {
        SpringApplication.run(WmsApplication.class, args);
    }
}
