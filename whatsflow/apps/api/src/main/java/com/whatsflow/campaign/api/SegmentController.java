package com.whatsflow.campaign.api;

import com.whatsflow.common.api.ApiResponse;
import com.whatsflow.campaign.service.CampaignSegmentationService;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.CustomerSegment;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/v1/segments")
@Tag(name = "Segments")
public class SegmentController {
    private final CampaignSegmentationService segments;

    public SegmentController(CampaignSegmentationService segments) {
        this.segments = segments;
    }

    @GetMapping
    public ApiResponse<List<CustomerSegment>> list() {
        return ApiResponse.ok(segments.list());
    }

    @PostMapping
    public ApiResponse<CustomerSegment> create(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Map<String, String>> rules = body.get("rules") instanceof List<?> l
                ? (List<Map<String, String>>) l : List.of();
        return ApiResponse.ok(segments.create(
                String.valueOf(body.get("name")),
                body.get("description") == null ? null : body.get("description").toString(),
                body.get("matchType") == null ? "AND" : body.get("matchType").toString(),
                rules));
    }

    @PostMapping("/{id}/preview")
    public ApiResponse<List<Customer>> preview(@PathVariable UUID id) {
        return ApiResponse.ok(segments.preview(id));
    }
}
