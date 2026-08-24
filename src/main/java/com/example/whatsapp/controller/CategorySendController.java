package com.example.whatsapp.controller;

import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.dto.CategorySendRequest;
import com.example.whatsapp.dto.SendResult;
import com.example.whatsapp.service.CompliantTemplateSendService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/send")
@RequiredArgsConstructor
@Tag(name = "Direct Send", description = "Business-initiated approved templates. No customer Hi required.")
public class CategorySendController {

    private final CompliantTemplateSendService sendService;

    @PostMapping("/template")
    @Operation(summary = "Send an approved template by name")
    public ResponseEntity<SendResult> template(@Valid @RequestBody CategorySendRequest request) {
        return ResponseEntity.ok(sendService.send(request, null));
    }

    @PostMapping("/utility")
    public ResponseEntity<SendResult> utility(@Valid @RequestBody CategorySendRequest request) {
        return ResponseEntity.ok(sendService.send(request, TemplateCategory.UTILITY));
    }

    @PostMapping("/marketing")
    public ResponseEntity<SendResult> marketing(@Valid @RequestBody CategorySendRequest request) {
        return ResponseEntity.ok(sendService.send(request, TemplateCategory.MARKETING));
    }
}
