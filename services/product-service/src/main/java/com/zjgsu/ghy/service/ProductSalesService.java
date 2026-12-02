package com.zjgsu.ghy.service;

import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.model.ProductSalesStat;
import com.zjgsu.ghy.model.SalesEventLog;
import com.zjgsu.ghy.repository.ProductSalesStatRepository;
import com.zjgsu.ghy.repository.SalesEventLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class ProductSalesService {

    private final ProductSalesStatRepository salesStatRepository;
    private final SalesEventLogRepository eventLogRepository;

    public ProductSalesService(ProductSalesStatRepository salesStatRepository,
                               SalesEventLogRepository eventLogRepository) {
        this.salesStatRepository = salesStatRepository;
        this.eventLogRepository = eventLogRepository;
    }

    @Transactional
    public boolean handle(OrderCreatedEvent event) {
        if (event.eventId() == null || event.eventId().isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (eventLogRepository.existsById(event.eventId())) {
            return false;
        }
        if (event.productId() == null || event.quantity() == null || event.quantity() <= 0) {
            throw new IllegalArgumentException("productId and positive quantity are required");
        }

        ProductSalesStat stat = salesStatRepository.findByProductId(event.productId())
                .orElseGet(() -> {
                    ProductSalesStat created = new ProductSalesStat();
                    created.setProductId(event.productId());
                    created.setSoldQuantity(0);
                    return created;
                });
        stat.setSoldQuantity(stat.getSoldQuantity() + event.quantity());
        salesStatRepository.save(stat);
        eventLogRepository.save(new SalesEventLog(
                event.eventId(), event.productId(), event.quantity(), Instant.now().toString()));
        return true;
    }

    public long soldQuantity(Long productId) {
        return salesStatRepository.findByProductId(productId)
                .map(ProductSalesStat::getSoldQuantity)
                .orElse(0L);
    }
}
