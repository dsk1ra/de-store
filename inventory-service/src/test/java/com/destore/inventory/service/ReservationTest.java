package com.destore.inventory.service;

import com.destore.inventory.dto.ConfirmReservationRequest;
import com.destore.inventory.entity.Inventory;
import com.destore.inventory.entity.Reservation;
import com.destore.inventory.entity.ReservationStatus;
import com.destore.inventory.repository.InventoryRepository;
import com.destore.inventory.repository.InventoryTransactionRepository;
import com.destore.inventory.repository.ReservationRepository;
import com.destore.messaging.InventoryCommand;
import com.destore.messaging.InventoryEvent;
import com.destore.messaging.OrderLine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Reserved stock is the thing two concurrent orders fight over, so the arithmetic
 * between quantity, reserved and available is worth pinning down.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReservationTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private InventoryTransactionRepository transactionRepository;

    @Mock
    private ReservationRepository reservationRepository;

    @Mock
    private KafkaTemplate<String, Object> kafka;

    private InventoryService service;
    private Inventory stock;

    @BeforeEach
    void setUp() {
        service = new InventoryService(inventoryRepository, transactionRepository, reservationRepository, kafka);
        ReflectionTestUtils.setField(service, "reservationExpiryMinutes", 15L);

        stock = Inventory.builder()
                .productCode("SKU-1")
                .quantity(10)
                .reservedQuantity(0)
                .lowStockThreshold(2)
                .storeId("EDI-01")
                .build();

        when(inventoryRepository.findByProductCode("SKU-1")).thenReturn(Optional.of(stock));
        when(inventoryRepository.save(any(Inventory.class))).thenAnswer(call -> call.getArgument(0));
        when(reservationRepository.save(any(Reservation.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void reservingHoldsUnitsWithoutRemovingThem() {
        service.reserveForOrder(command(InventoryCommand.Type.RESERVE_STOCK, 4));

        assertThat(stock.getQuantity()).isEqualTo(10);
        assertThat(stock.getReservedQuantity()).isEqualTo(4);
        assertThat(stock.getAvailableQuantity()).isEqualTo(6);
        assertThat(publishedEvent().getType()).isEqualTo(InventoryEvent.Type.STOCK_RESERVED);
    }

    @Test
    void aReservationCannotDipIntoUnitsAlreadyHeld() {
        stock.setReservedQuantity(8);

        service.reserveForOrder(command(InventoryCommand.Type.RESERVE_STOCK, 3));

        InventoryEvent event = publishedEvent();
        assertThat(event.getType()).isEqualTo(InventoryEvent.Type.STOCK_RESERVATION_FAILED);
        assertThat(event.getReason()).contains("requested 3, available 2");
        assertThat(stock.getReservedQuantity()).isEqualTo(8);
    }

    @Test
    void aMultiLineOrderReservesNothingWhenOneLineCannotBeMet() {
        Inventory other = Inventory.builder()
                .productCode("SKU-2").quantity(1).reservedQuantity(0)
                .lowStockThreshold(1).storeId("EDI-01").build();
        when(inventoryRepository.findByProductCode("SKU-2")).thenReturn(Optional.of(other));

        service.reserveForOrder(InventoryCommand.builder()
                .type(InventoryCommand.Type.RESERVE_STOCK)
                .sagaId("saga-1")
                .orderId("order-1")
                .storeId("EDI-01")
                .lines(List.of(
                        OrderLine.builder().productCode("SKU-1").quantity(2).build(),
                        OrderLine.builder().productCode("SKU-2").quantity(5).build()))
                .build());

        assertThat(publishedEvent().getType()).isEqualTo(InventoryEvent.Type.STOCK_RESERVATION_FAILED);
        assertThat(stock.getReservedQuantity()).isZero();
        assertThat(other.getReservedQuantity()).isZero();
        verify(reservationRepository, never()).save(any());
    }

    @Test
    void anUnknownProductFailsTheStepRatherThanThrowing() {
        when(inventoryRepository.findByProductCode("SKU-9")).thenReturn(Optional.empty());

        service.reserveForOrder(InventoryCommand.builder()
                .type(InventoryCommand.Type.RESERVE_STOCK)
                .sagaId("saga-1")
                .orderId("order-1")
                .lines(List.of(OrderLine.builder().productCode("SKU-9").quantity(1).build()))
                .build());

        InventoryEvent event = publishedEvent();
        assertThat(event.getType()).isEqualTo(InventoryEvent.Type.STOCK_RESERVATION_FAILED);
        assertThat(event.getReason()).contains("Unknown product");
    }

    @Test
    void confirmingTurnsAHoldIntoASale() {
        Reservation reservation = pendingReservation(4);
        when(reservationRepository.findById("res-1")).thenReturn(Optional.of(reservation));
        stock.setReservedQuantity(4);

        service.confirmReservation(ConfirmReservationRequest.builder()
                .reservationId("res-1").notes("confirmed").build());

        assertThat(stock.getQuantity()).isEqualTo(6);
        assertThat(stock.getReservedQuantity()).isZero();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
    }

    @Test
    void releasingAConfirmedReservationPutsTheStockBack() {
        Reservation reservation = pendingReservation(4);
        reservation.setStatus(ReservationStatus.CONFIRMED);
        stock.setQuantity(6);
        when(reservationRepository.findByOrderId("order-1")).thenReturn(List.of(reservation));

        service.releaseForOrder(command(InventoryCommand.Type.RELEASE_STOCK, 4));

        assertThat(stock.getQuantity()).isEqualTo(10);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(publishedEvent().getType()).isEqualTo(InventoryEvent.Type.STOCK_RELEASED);
    }

    @Test
    void releasingAPendingReservationOnlyFreesTheHold() {
        Reservation reservation = pendingReservation(4);
        stock.setReservedQuantity(4);
        when(reservationRepository.findByOrderId("order-1")).thenReturn(List.of(reservation));

        service.releaseForOrder(command(InventoryCommand.Type.RELEASE_STOCK, 4));

        assertThat(stock.getQuantity()).isEqualTo(10);
        assertThat(stock.getReservedQuantity()).isZero();
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
    }

    @Test
    void releasingWithNothingHeldStillAcknowledges() {
        when(reservationRepository.findByOrderId("order-1")).thenReturn(List.of());

        service.releaseForOrder(command(InventoryCommand.Type.RELEASE_STOCK, 4));

        // the saga is waiting on this reply; silence would hang it in COMPENSATING
        assertThat(publishedEvent().getType()).isEqualTo(InventoryEvent.Type.STOCK_RELEASED);
    }

    @Test
    void droppingBelowTheThresholdRaisesLowStock() {
        stock.setQuantity(3);
        stock.setLowStockThreshold(5);

        service.reserveForOrder(command(InventoryCommand.Type.RESERVE_STOCK, 1));

        ArgumentCaptor<Object> payloads = ArgumentCaptor.forClass(Object.class);
        verify(kafka, atLeastOnce()).send(anyString(), anyString(), payloads.capture());
        assertThat(payloads.getAllValues()).anySatisfy(payload ->
                assertThat(((InventoryEvent) payload).getType()).isEqualTo(InventoryEvent.Type.LOW_STOCK));
    }

    private InventoryCommand command(InventoryCommand.Type type, int quantity) {
        return InventoryCommand.builder()
                .type(type)
                .sagaId("saga-1")
                .orderId("order-1")
                .storeId("EDI-01")
                .lines(List.of(OrderLine.builder().productCode("SKU-1").quantity(quantity).build()))
                .build();
    }

    private Reservation pendingReservation(int quantity) {
        return Reservation.builder()
                .reservationId("res-1")
                .productCode("SKU-1")
                .orderId("order-1")
                .quantity(quantity)
                .status(ReservationStatus.PENDING)
                .expiresAt(java.time.LocalDateTime.now().plusMinutes(15))
                .build();
    }

    /** The last event published to the inventory topic. */
    private InventoryEvent publishedEvent() {
        ArgumentCaptor<Object> payloads = ArgumentCaptor.forClass(Object.class);
        verify(kafka, atLeastOnce()).send(anyString(), anyString(), payloads.capture());
        List<Object> all = payloads.getAllValues();
        return (InventoryEvent) all.get(all.size() - 1);
    }
}
