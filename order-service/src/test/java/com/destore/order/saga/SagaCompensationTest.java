package com.destore.order.saga;

import com.destore.messaging.*;
import com.destore.order.entity.*;
import com.destore.order.repository.OrderRepository;
import com.destore.order.repository.SagaInstanceRepository;
import com.destore.order.repository.SagaStepRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * The forward path is easy to eyeball; compensation is where an order silently
 * leaves stock reserved or points awarded. These cover the transitions that decide it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SagaCompensationTest {

    private static final String SAGA_ID = "saga-1";
    private static final String ORDER_ID = "order-1";

    @Mock
    private SagaInstanceRepository sagaRepository;

    @Mock
    private SagaStepRepository stepRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private SagaCommandSender sender;

    private SagaOrchestrator orchestrator;
    private SagaInstance saga;
    private CustomerOrder order;

    @BeforeEach
    void setUp() {
        orchestrator = new SagaOrchestrator(sagaRepository, stepRepository, orderRepository, sender);
        ReflectionTestUtils.setField(orchestrator, "financeThreshold", new BigDecimal("1000"));

        order = CustomerOrder.builder()
                .orderId(ORDER_ID)
                .customerId("cust-1")
                .storeId("EDI-01")
                .status(OrderStatus.PENDING)
                .paymentMethod(PaymentMethod.CARD)
                .items(new ArrayList<>())
                .build();
        order.getItems().add(OrderItem.builder()
                .order(order)
                .productCode("SKU-1")
                .quantity(2)
                .unitPrice(new BigDecimal("10.00"))
                .build());

        saga = SagaInstance.builder()
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .customerId("cust-1")
                .storeId("EDI-01")
                .status(SagaStatus.RUNNING)
                .currentStep(SagaStep.QUOTE_PRICE)
                .paymentMethod(PaymentMethod.CARD)
                .pendingCompensations(0)
                .startedAt(LocalDateTime.now())
                .lastStepAt(LocalDateTime.now())
                .build();

        when(sagaRepository.findBySagaIdForUpdate(SAGA_ID)).thenReturn(Optional.of(saga));
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(stepRepository.findBySagaIdOrderByIdAsc(anyString())).thenReturn(List.of());
    }

    @Test
    void aQuoteMovesTheSagaOnToReservingStock() {
        orchestrator.onPricingEvent(priceQuoted());

        assertThat(saga.getCurrentStep()).isEqualTo(SagaStep.RESERVE_STOCK);
        assertThat(order.getTotal()).isEqualByComparingTo("24.99");
        verify(sender).reserveStock(eq(saga), any());
        verify(sender, never()).publishOrderCancelled(any(), any());
    }

    @Test
    void aCardOrderSkipsFinanceApproval() {
        saga.setCurrentStep(SagaStep.RESERVE_STOCK);
        saga.setTotal(new BigDecimal("24.99"));

        orchestrator.onInventoryEvent(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RESERVED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .reservationIds(List.of("res-1"))
                .build());

        assertThat(saga.getCurrentStep()).isEqualTo(SagaStep.CONFIRM_STOCK);
        verify(sender).confirmStock(eq(saga), any());
        verify(sender, never()).requestFinance(any());
    }

    @Test
    void creditOverTheThresholdGoesThroughFinance() {
        saga.setCurrentStep(SagaStep.RESERVE_STOCK);
        saga.setPaymentMethod(PaymentMethod.CREDIT);
        saga.setTotal(new BigDecimal("1500.00"));

        orchestrator.onInventoryEvent(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RESERVED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .build());

        assertThat(saga.getCurrentStep()).isEqualTo(SagaStep.FINANCE_APPROVAL);
        verify(sender).requestFinance(saga);
    }

    @Test
    void failingBeforeAnythingIsHeldCancelsWithoutCompensating() {
        saga.setCurrentStep(SagaStep.RESERVE_STOCK);
        when(stepRepository.findBySagaIdOrderByIdAsc(SAGA_ID))
                .thenReturn(List.of(step(1L, SagaStep.QUOTE_PRICE, StepStatus.COMPLETED)));

        orchestrator.onInventoryEvent(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RESERVATION_FAILED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .reason("Insufficient stock for SKU-1: requested 2, available 0")
                .build());

        // a quote mutated nothing, so there is nothing to undo and the order settles now
        verify(sender, never()).releaseStock(any(), any());
        verify(sender).publishOrderCancelled(eq(saga), eq(order));
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).contains("Insufficient stock");
    }

    @Test
    void aLateFailureUndoesEveryCompletedStepOnceAndInReverse() {
        saga.setCurrentStep(SagaStep.CREATE_SHIPMENT);
        when(stepRepository.findBySagaIdOrderByIdAsc(SAGA_ID)).thenReturn(List.of(
                step(1L, SagaStep.QUOTE_PRICE, StepStatus.COMPLETED),
                step(2L, SagaStep.RESERVE_STOCK, StepStatus.COMPLETED),
                step(3L, SagaStep.CONFIRM_STOCK, StepStatus.COMPLETED),
                step(4L, SagaStep.AWARD_POINTS, StepStatus.COMPLETED)));

        orchestrator.onFulfilmentEvent(FulfilmentEvent.builder()
                .type(FulfilmentEvent.Type.SHIPMENT_FAILED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .reason("No delivery address on order " + ORDER_ID)
                .build());

        InOrder inOrder = inOrder(sender);
        inOrder.verify(sender).reversePoints(saga);
        inOrder.verify(sender).releaseStock(eq(saga), any());

        // reserve and confirm both touched stock but one release undoes both
        verify(sender, times(1)).releaseStock(eq(saga), any());
        verify(sender, never()).cancelFinance(any());
        verify(sender, never()).cancelShipment(any());

        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATING);
        assertThat(saga.getPendingCompensations()).isEqualTo(2);
        // the order is not cancelled until every compensation is acknowledged
        verify(sender, never()).publishOrderCancelled(any(), any());
    }

    @Test
    void theOrderIsOnlyCancelledOnceEveryCompensationIsAcknowledged() {
        saga.setStatus(SagaStatus.COMPENSATING);
        saga.setPendingCompensations(2);
        saga.setFailureReason("No delivery address");

        orchestrator.onClientEvent(ClientEvent.builder()
                .type(ClientEvent.Type.POINTS_REVERSED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .build());

        assertThat(saga.getPendingCompensations()).isEqualTo(1);
        verify(sender, never()).publishOrderCancelled(any(), any());

        orchestrator.onInventoryEvent(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RELEASED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .build());

        assertThat(saga.getPendingCompensations()).isZero();
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(sender).publishOrderCancelled(saga, order);
    }

    @Test
    void repliesForAStepTheSagaHasMovedPastAreIgnored() {
        saga.setCurrentStep(SagaStep.AWARD_POINTS);

        // a redelivered reservation reply from earlier in the saga
        orchestrator.onInventoryEvent(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RESERVED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .build());

        assertThat(saga.getCurrentStep()).isEqualTo(SagaStep.AWARD_POINTS);
        verify(sender, never()).confirmStock(any(), any());
    }

    @Test
    void lowStockBroadcastsAreNotSagaReplies() {
        orchestrator.onInventoryEvent(InventoryEvent.builder()
                .type(InventoryEvent.Type.LOW_STOCK)
                .productCode("SKU-1")
                .quantity(2)
                .threshold(10)
                .build());

        verifyNoInteractions(sender);
    }

    private PricingEvent priceQuoted() {
        return PricingEvent.builder()
                .type(PricingEvent.Type.PRICE_QUOTED)
                .sagaId(SAGA_ID)
                .orderId(ORDER_ID)
                .lines(List.of(OrderLine.builder()
                        .productCode("SKU-1")
                        .productName("Test product")
                        .quantity(2)
                        .unitPrice(new BigDecimal("10.00"))
                        .build()))
                .subtotal(new BigDecimal("20.00"))
                .discount(BigDecimal.ZERO)
                .deliveryCharge(new BigDecimal("4.99"))
                .total(new BigDecimal("24.99"))
                .build();
    }

    private SagaStepRecord step(Long id, SagaStep step, StepStatus status) {
        return SagaStepRecord.builder().id(id).sagaId(SAGA_ID).step(step).status(status).build();
    }
}
