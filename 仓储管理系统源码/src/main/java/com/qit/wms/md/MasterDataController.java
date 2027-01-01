package com.qit.wms.md;

import com.qit.wms.adm.LogOp;
import com.qit.wms.common.ApiResponse;
import com.qit.wms.common.RequireRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** M-01 基础数据接口。 */
@RestController
@RequestMapping("/api/v1")
public class MasterDataController {

    private final MasterDataService service;

    public MasterDataController(MasterDataService service) {
        this.service = service;
    }

    @GetMapping("/skus")
    public ApiResponse<List<Map<String, Object>>> skus(@RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) String category) {
        return ApiResponse.ok(service.listSkus(keyword, category));
    }

    @GetMapping("/sku-categories")
    public ApiResponse<List<String>> categories() {
        return ApiResponse.ok(service.categories());
    }

    @PostMapping("/skus")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR", "ROLE_RECEIVER"})
    @LogOp("新增商品")
    public ApiResponse<Map<String, Object>> createSku(@RequestBody Map<String, Object> body) {
        return ApiResponse.ok(service.createSku(body));
    }

    @PutMapping("/skus/{id}")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("修改商品")
    public ApiResponse<Void> updateSku(@PathVariable long id, @RequestBody Map<String, Object> body) {
        service.updateSku(id, body);
        return ApiResponse.ok();
    }

    @PostMapping("/skus/{id}/disable")
    @RequireRole({"ROLE_ADMIN", "ROLE_SUPERVISOR"})
    @LogOp("停用商品")
    public ApiResponse<Void> disable(@PathVariable long id) {
        service.disableSku(id);
        return ApiResponse.ok();
    }

    @GetMapping("/warehouses")
    public ApiResponse<List<Map<String, Object>>> warehouses() {
        return ApiResponse.ok(service.warehouseTree());
    }

    @GetMapping("/locations")
    public ApiResponse<List<Map<String, Object>>> locations() {
        return ApiResponse.ok(service.listLocations());
    }

    @GetMapping("/partners")
    public ApiResponse<List<Map<String, Object>>> partners(@RequestParam(required = false) String type) {
        return ApiResponse.ok(service.listPartners(type));
    }
}
