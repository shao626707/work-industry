package com.qit.wms.rpt;

import com.qit.wms.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** M-06 报表与看板接口。 */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/dashboard")
    public ApiResponse<Map<String, Object>> dashboard() {
        return ApiResponse.ok(service.dashboard());
    }

    @GetMapping("/io-summary")
    public ApiResponse<Map<String, Object>> ioSummary(@RequestParam(required = false) String start,
                                                     @RequestParam(required = false) String end) {
        return ApiResponse.ok(service.ioSummary(start, end));
    }

    @GetMapping("/turnover")
    public ApiResponse<List<Map<String, Object>>> turnover(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.ok(service.turnover(days));
    }
}
