package com.whatsflow.conversation.service;


import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.dto.ConversationListItem;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.tenant.TenantContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ConversationService {
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final CustomerRepository customers;
    private final DemoProperties demo;

    public ConversationService(ConversationRepository conversations, MessageRepository messages,
                               CustomerRepository customers, DemoProperties demo) {
        this.conversations = conversations;
        this.messages = messages;
        this.customers = customers;
        this.demo = demo;
    }

    @Transactional(readOnly = true)
    public Page<ConversationListItem> list(Pageable pageable) {
        UUID tenantId = TenantContext.requireTenantId();
        Page<Conversation> page = conversations.findByTenantIdAndDeletedFalseOrderByLastMessageAtDescModifiedDateDesc(
                tenantId, pageable);
        Set<UUID> customerIds = page.getContent().stream()
                .map(Conversation::getCustomerId)
                .collect(Collectors.toCollection(HashSet::new));
        Map<UUID, Customer> byId = customers.findAllById(customerIds).stream()
                .collect(Collectors.toMap(Customer::getId, Function.identity()));
        Set<String> demoTails = demoMobileTails();
        List<ConversationListItem> items = new ArrayList<>();
        for (Conversation c : page.getContent()) {
            Customer customer = byId.get(c.getCustomerId());
            items.add(toItem(tenantId, c, customer, demoTails));
        }
        items.sort(Comparator
                .comparing(ConversationListItem::demoContact).reversed()
                .thenComparing(ConversationListItem::lastMessageAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return new PageImpl<>(items, page.getPageable(), page.getTotalElements());
    }

    @Transactional
    public Conversation assign(UUID id, UUID agentId) {
        Conversation c = require(id);
        c.setAssignedUserId(agentId);
        c.setStatus("ASSIGNED");
        return conversations.save(c);
    }

    @Transactional(readOnly = true)
    public Page<Message> timeline(UUID conversationId, Pageable pageable) {
        require(conversationId);
        return messages.findByTenantIdAndConversationIdAndDeletedFalseOrderByCreatedDateDesc(
                TenantContext.requireTenantId(), conversationId, pageable);
    }

    private ConversationListItem toItem(UUID tenantId, Conversation c, Customer customer, Set<String> demoTails) {
        Instant lastAt = messages.findFirstByTenantIdAndConversationIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, c.getId())
                .map(m -> m.getSentAt() != null ? m.getSentAt() : m.getCreatedDate())
                .orElse(null);
        if (lastAt == null) {
            lastAt = c.getLastMessageAt();
        }
        if (lastAt == null) {
            lastAt = c.getLastCustomerMessageAt();
        }
        if (lastAt == null) {
            lastAt = c.getModifiedDate() != null ? c.getModifiedDate() : c.getCreatedDate();
        }
        String mobile = customer != null ? customer.getMobileE164() : "";
        String digits = mobile == null ? "" : mobile.replaceAll("\\D", "");
        boolean demoContact = demoTails.stream().anyMatch(digits::endsWith);
        String name = customer != null && customer.getName() != null && !customer.getName().isBlank()
                ? customer.getName()
                : ("Chat " + String.valueOf(c.getId()).substring(0, 8));
        return new ConversationListItem(
                c.getId(),
                c.getCustomerId(),
                name,
                mobile,
                c.getLastMessagePreview(),
                lastAt,
                c.getLastCustomerMessageAt(),
                c.getUnreadCount(),
                c.getStatus(),
                c.getCreatedDate(),
                c.getModifiedDate(),
                demoContact
        );
    }

    private Set<String> demoMobileTails() {
        Set<String> tails = new HashSet<>();
        addTail(tails, demo.resolveCustomer1());
        addTail(tails, demo.resolveCustomer2());
        addTail(tails, demo.resolveCustomer3());
        return tails;
    }

    private static void addTail(Set<String> tails, String digits) {
        if (digits == null || digits.length() < 10) {
            return;
        }
        tails.add(digits.substring(digits.length() - 10));
    }

    private Conversation require(UUID id) {
        return conversations.findByIdAndTenantIdAndDeletedFalse(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("Conversation not found"));
    }
}
