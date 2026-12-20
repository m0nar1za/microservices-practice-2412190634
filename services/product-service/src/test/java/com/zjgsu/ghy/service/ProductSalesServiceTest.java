package com.zjgsu.ghy.service;

import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.model.ProductSalesStat;
import com.zjgsu.ghy.model.SalesEventLog;
import com.zjgsu.ghy.repository.ProductRepository;
import com.zjgsu.ghy.repository.ProductSalesStatRepository;
import com.zjgsu.ghy.repository.SalesEventLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductSalesServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ProductSalesStatRepository salesStatRepository;

    @Mock
    private SalesEventLogRepository eventLogRepository;

    @InjectMocks
    private ProductSalesService salesService;

    @Test
    void cancellationDecrementsSoldQuantityWhenCreatedWasProcessed() {
        ProductSalesStat stat = new ProductSalesStat();
        stat.setProductId(1L);
        stat.setSoldQuantity(5);
        when(eventLogRepository.existsById("cancel-1")).thenReturn(false);
        when(eventLogRepository.existsByOrderIdAndEventType(10L, "ORDER_CREATED")).thenReturn(true);
        when(salesStatRepository.findByProductId(1L)).thenReturn(Optional.of(stat));

        boolean processed = salesService.handleCancellation(
                new OrderCancelledEvent("cancel-1", "ORDER_CANCELLED", 10L, 1L, 1L, 2, "now"));

        assertTrue(processed);
        assertEquals(3, stat.getSoldQuantity());
        verify(salesStatRepository).save(stat);
        verify(eventLogRepository).save(any(SalesEventLog.class));
    }

    @Test
    void cancellationBeforeCreatedDoesNotDecrementOtherOrdersSales() {
        ProductSalesStat stat = new ProductSalesStat();
        stat.setProductId(1L);
        stat.setSoldQuantity(5);
        when(eventLogRepository.existsById("cancel-2")).thenReturn(false);
        when(eventLogRepository.existsByOrderIdAndEventType(11L, "ORDER_CREATED")).thenReturn(false);

        boolean processed = salesService.handleCancellation(
                new OrderCancelledEvent("cancel-2", "ORDER_CANCELLED", 11L, 1L, 1L, 2, "now"));

        assertTrue(processed);
        assertEquals(5, stat.getSoldQuantity());
        verify(salesStatRepository, never()).findByProductId(any());
        verify(salesStatRepository, never()).save(any());
        verify(eventLogRepository).save(any(SalesEventLog.class));
    }

    @Test
    void createdAfterCancellationDoesNotIncrementSales() {
        when(eventLogRepository.existsById("created-1")).thenReturn(false);
        when(eventLogRepository.existsByOrderIdAndEventType(10L, "ORDER_CANCELLED")).thenReturn(true);

        boolean processed = salesService.handle(
                new OrderCreatedEvent("created-1", "ORDER_CREATED", 10L, 1L, 1L, 2, "now"));

        assertTrue(processed);
        verify(salesStatRepository, never()).findByProductId(any());
        verify(salesStatRepository, never()).save(any());
        verify(eventLogRepository).save(any(SalesEventLog.class));
    }
}
