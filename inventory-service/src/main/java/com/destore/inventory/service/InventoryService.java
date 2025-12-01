package com.destore.inventory.service;

import com.destore.exception.DuplicateResourceException;
import com.destore.exception.InsufficientStockException;
import com.destore.exception.ResourceNotFoundException;
import com.destore.inventory.dto.*;
import com.destore.inventory.entity.*;
import com.destore.inventory.repository.InventoryRepository;
import com.destore.inventory.repository.InventoryTransactionRepository;
import com.destore.inventory.repository.ReservationRepository;
import com.destore.messaging.InventoryCommand;
import com.destore.messaging.InventoryEvent;
import com.destore.messaging.OrderLine;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final InventoryTransactionRepository transactionRepository;
    private final ReservationRepository reservationRepository;
    private final KafkaTemplate<String, Object> kafka;

    @Value("${inventory.reservation.expiry-minutes:15}")
    private long reservationExpiryMinutes;

    // ---------------------------------------------------------------- stock

    @Transactional
    public Inventory createInventory(InventoryCreateRequest request) {
        if (inventoryRepository.existsByProductCode(request.getProductCode())) {
            throw new DuplicateResourceException("Inventory", request.getProductCode());
        }

        Inventory inventory = Inventory.builder()
                .productCode(request.getProductCode())
                .quantity(request.getQuantity() != null ? request.getQuantity() : 0)
                .reservedQuantity(0)
                .lowStockThreshold(request.getLowStockThreshold() != null ? request.getLowStockThreshold() : 10)
                .storeId(request.getStoreId())
                .build();

        Inventory saved = inventoryRepository.save(inventory);
        logTransaction(saved.getProductCode(), TransactionType.RESTOCK, saved.getQuantity(), 0, saved.getQuantity(), null);
        return saved;
    }

    public Inventory getInventory(String productCode) {
        return inventoryRepository.findByProductCode(productCode)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory", productCode));
    }

    public List<Inventory> getAllInventory() {
        return inventoryRepository.findAll();
    }

    @Transactional
    public Inventory updateQuantity(String productCode, Integer quantity, TransactionType transactionType) {
        return updateQuantity(productCode, quantity, transactionType, null);
    }

    @Transactional
    public Inventory updateQuantity(String productCode, Integer quantity, TransactionType transactionType,
                                    Integer lowStockThreshold) {
        Inventory inventory = getInventory(productCode);
        Integer previousQuantity = inventory.getQuantity();

        if (quantity != null) {
            inventory.setQuantity(quantity);
        }
        if (lowStockThreshold != null && lowStockThreshold >= 0) {
            inventory.setLowStockThreshold(lowStockThreshold);
        }

        Inventory updated = inventoryRepository.save(inventory);

        if (quantity != null) {
            logTransaction(productCode, transactionType, Math.abs(quantity - previousQuantity),
                    previousQuantity, quantity, null);
        }

        checkLowStock(updated);
        return updated;
    }

    @Transactional
    public Inventory deductStock(String productCode, Integer quantity) {
        Inventory inventory = getInventory(productCode);
        Integer previousQuantity = inventory.getQuantity();

        if (inventory.getQuantity() < quantity) {
            throw new InsufficientStockException(inventory.getQuantity(), quantity);
        }

        inventory.setQuantity(previousQuantity - quantity);
        Inventory updated = inventoryRepository.save(inventory);

        logTransaction(productCode, TransactionType.SALE, quantity, previousQuantity, updated.getQuantity(), null);
        checkLowStock(updated);
        return updated;
    }

    @Transactional
    public Inventory restockInventory(String productCode, Integer quantity) {
        Inventory inventory = getInventory(productCode);
        Integer previousQuantity = inventory.getQuantity();

        inventory.setQuantity(previousQuantity + quantity);
        Inventory updated = inventoryRepository.save(inventory);

        logTransaction(productCode, TransactionType.RESTOCK, quantity, previousQuantity, updated.getQuantity(), null);
        return updated;
    }

    public List<Inventory> getLowStockItems(String storeId) {
        return inventoryRepository.findAll().stream()
                .filter(inventory -> {
                    boolean storeMatch = storeId == null || storeId.isEmpty() || storeId.equals(inventory.getStoreId());
                    return storeMatch && inventory.getAvailableQuantity() <= inventory.getLowStockThreshold();
                })
                .toList();
    }

    public void checkLowStockProducts() {
        List<Inventory> allInventory = inventoryRepository.findAll();
        allInventory.forEach(this::checkLowStock);
        log.info("Low stock check completed for {} products", allInventory.size());
    }

    // ---------------------------------------------------------------- reservations

    /**
     * Reserves stock without deducting it: available quantity is quantity minus
     * reserved, so two orders cannot both reserve the last unit.
     */
    @Transactional
    public ReservationResponse reserveStock(String productCode, ReservationRequest request) {
        Reservation reservation = reserve(productCode, request.getQuantity(), null, request.getNotes());
        return ReservationResponse.builder()
                .reservationId(reservation.getReservationId())
                .productCode(reservation.getProductCode())
                .reservedQuantity(reservation.getQuantity())
                .expiresAt(reservation.getExpiresAt())
                .build();
    }

    @Transactional
    public ReservationDetailsResponse confirmReservation(ConfirmReservationRequest request) {
        Reservation reservation = findReservation(request.getReservationId());
        requireStatus(reservation, ReservationStatus.PENDING);

        Inventory inventory = getInventory(reservation.getProductCode());
        int previousQuantity = inventory.getQuantity();

        // the units were already held back; confirming turns the hold into a sale
        inventory.setQuantity(previousQuantity - reservation.getQuantity());
        inventory.setReservedQuantity(Math.max(0, inventory.getReservedQuantity() - reservation.getQuantity()));
        inventoryRepository.save(inventory);

        reservation.setStatus(ReservationStatus.CONFIRMED);
        reservation.setProcessedAt(LocalDateTime.now());
        reservation.setNotes(request.getNotes());
        reservationRepository.save(reservation);

        logTransaction(reservation.getProductCode(), TransactionType.SALE, reservation.getQuantity(),
                previousQuantity, inventory.getQuantity(), reservation.getReservationId());
        checkLowStock(inventory);

        return toDetails(reservation);
    }

    @Transactional
    public ReservationDetailsResponse cancelReservation(CancelReservationRequest request) {
        Reservation reservation = findReservation(request.getReservationId());
        return toDetails(release(reservation, ReservationStatus.CANCELLED, request.getReason()));
    }

    public ReservationDetailsResponse getReservation(String reservationId) {
        return toDetails(findReservation(reservationId));
    }

    public List<ReservationDetailsResponse> getAllReservations() {
        return reservationRepository.findAll().stream().map(this::toDetails).toList();
    }

    public List<ReservationDetailsResponse> getReservationsByStatus(ReservationStatus status) {
        return reservationRepository.findByStatus(status).stream().map(this::toDetails).toList();
    }

    public List<ReservationDetailsResponse> getReservationsByProduct(String productCode) {
        return reservationRepository.findByProductCode(productCode).stream().map(this::toDetails).toList();
    }

    /** Held stock that nobody confirmed goes back on the shelf. */
    @Transactional
    public int releaseExpiredReservations() {
        List<Reservation> expired = reservationRepository
                .findExpiredReservations(ReservationStatus.PENDING, LocalDateTime.now());

        for (Reservation reservation : expired) {
            release(reservation, ReservationStatus.EXPIRED, "Reservation expired");
        }

        if (!expired.isEmpty()) {
            log.info("Released {} expired reservation(s)", expired.size());
        }
        return expired.size();
    }

    // ---------------------------------------------------------------- saga steps

    /**
     * Saga step 2. All lines succeed or none do — a partial reservation would leave
     * stock held for an order that can never complete.
     */
    @Transactional
    public void reserveForOrder(InventoryCommand command) {
        List<OrderLine> lines = command.getLines() == null ? List.of() : command.getLines();

        for (OrderLine line : lines) {
            Optional<Inventory> inventory = inventoryRepository.findByProductCode(line.getProductCode());
            if (inventory.isEmpty()) {
                publishReservationFailed(command, "Unknown product: " + line.getProductCode());
                return;
            }
            if (inventory.get().getAvailableQuantity() < line.getQuantity()) {
                publishReservationFailed(command, "Insufficient stock for %s: requested %d, available %d"
                        .formatted(line.getProductCode(), line.getQuantity(),
                                inventory.get().getAvailableQuantity()));
                return;
            }
        }

        List<String> reservationIds = new ArrayList<>();
        for (OrderLine line : lines) {
            Reservation reservation = reserve(line.getProductCode(), line.getQuantity(), command.getOrderId(),
                    "Saga " + command.getSagaId());
            reservationIds.add(reservation.getReservationId());
        }

        publish(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RESERVED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .storeId(command.getStoreId())
                .reservationIds(reservationIds)
                .occurredAt(LocalDateTime.now())
                .build());

        log.info("Reserved {} line(s) for order {}", reservationIds.size(), command.getOrderId());
    }

    /** Saga step 4: turn the holds into sales. */
    @Transactional
    public void confirmForOrder(InventoryCommand command) {
        List<Reservation> reservations = reservationRepository
                .findByOrderIdAndStatus(command.getOrderId(), ReservationStatus.PENDING);

        for (Reservation reservation : reservations) {
            confirmReservation(ConfirmReservationRequest.builder()
                    .reservationId(reservation.getReservationId())
                    .notes("Confirmed by saga " + command.getSagaId())
                    .build());
        }

        publish(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_CONFIRMED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .storeId(command.getStoreId())
                .occurredAt(LocalDateTime.now())
                .build());
    }

    /**
     * Compensation for steps 2 and 4. A still-pending hold is simply dropped; one that
     * was already confirmed has to be put back as stock. Always acknowledges, so the
     * saga can finish even when there was nothing to undo.
     */
    @Transactional
    public void releaseForOrder(InventoryCommand command) {
        List<Reservation> reservations = reservationRepository.findByOrderId(command.getOrderId());

        for (Reservation reservation : reservations) {
            switch (reservation.getStatus()) {
                case PENDING -> release(reservation, ReservationStatus.CANCELLED,
                        "Compensated by saga " + command.getSagaId());
                case CONFIRMED -> {
                    restockInventory(reservation.getProductCode(), reservation.getQuantity());
                    reservation.setStatus(ReservationStatus.CANCELLED);
                    reservation.setProcessedAt(LocalDateTime.now());
                    reservation.setNotes("Restocked by compensation for saga " + command.getSagaId());
                    reservationRepository.save(reservation);
                }
                default -> {
                    // already cancelled or expired: nothing held, nothing to give back
                }
            }
        }

        publish(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RELEASED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .storeId(command.getStoreId())
                .occurredAt(LocalDateTime.now())
                .build());

        log.info("Released {} reservation(s) for order {}", reservations.size(), command.getOrderId());
    }

    // ---------------------------------------------------------------- internals

    private Reservation reserve(String productCode, Integer quantity, String orderId, String notes) {
        Inventory inventory = getInventory(productCode);

        if (inventory.getAvailableQuantity() < quantity) {
            throw new InsufficientStockException(inventory.getAvailableQuantity(), quantity);
        }

        inventory.setReservedQuantity(inventory.getReservedQuantity() + quantity);
        inventoryRepository.save(inventory);

        Reservation reservation = reservationRepository.save(Reservation.builder()
                .reservationId(UUID.randomUUID().toString())
                .productCode(productCode)
                .orderId(orderId)
                .quantity(quantity)
                .initialNotes(notes)
                .status(ReservationStatus.PENDING)
                .expiresAt(LocalDateTime.now().plus(Duration.ofMinutes(reservationExpiryMinutes)))
                .build());

        logTransaction(productCode, TransactionType.RESERVATION, quantity,
                inventory.getQuantity(), inventory.getQuantity(), reservation.getReservationId());
        checkLowStock(inventory);

        return reservation;
    }

    /** Frees held units without touching the on-hand quantity. */
    private Reservation release(Reservation reservation, ReservationStatus status, String reason) {
        requireStatus(reservation, ReservationStatus.PENDING);

        Inventory inventory = getInventory(reservation.getProductCode());
        inventory.setReservedQuantity(Math.max(0, inventory.getReservedQuantity() - reservation.getQuantity()));
        inventoryRepository.save(inventory);

        reservation.setStatus(status);
        reservation.setProcessedAt(LocalDateTime.now());
        reservation.setNotes(reason);
        reservationRepository.save(reservation);

        logTransaction(reservation.getProductCode(), TransactionType.RELEASE, reservation.getQuantity(),
                inventory.getQuantity(), inventory.getQuantity(), reservation.getReservationId());

        return reservation;
    }

    private Reservation findReservation(String reservationId) {
        return reservationRepository.findById(reservationId)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", reservationId));
    }

    private void requireStatus(Reservation reservation, ReservationStatus expected) {
        if (reservation.getStatus() != expected) {
            throw new IllegalStateException("Reservation %s is %s, expected %s"
                    .formatted(reservation.getReservationId(), reservation.getStatus(), expected));
        }
    }

    private ReservationDetailsResponse toDetails(Reservation reservation) {
        Long minutesToExpiry = reservation.getStatus() == ReservationStatus.PENDING
                ? Duration.between(LocalDateTime.now(), reservation.getExpiresAt()).toMinutes()
                : null;

        return ReservationDetailsResponse.builder()
                .reservationId(reservation.getReservationId())
                .productCode(reservation.getProductCode())
                .quantity(reservation.getQuantity())
                .initialNotes(reservation.getInitialNotes())
                .status(reservation.getStatus())
                .createdAt(reservation.getCreatedAt())
                .expiresAt(reservation.getExpiresAt())
                .processedAt(reservation.getProcessedAt())
                .notes(reservation.getNotes())
                .timeToExpiryMinutes(minutesToExpiry)
                .build();
    }

    private void logTransaction(String productCode, TransactionType type, Integer quantity,
                                Integer previousQuantity, Integer newQuantity, String referenceId) {
        transactionRepository.save(InventoryTransaction.builder()
                .productCode(productCode)
                .transactionType(type)
                .quantity(quantity)
                .previousQuantity(previousQuantity)
                .newQuantity(newQuantity)
                .referenceId(referenceId)
                .build());
    }

    private void checkLowStock(Inventory inventory) {
        if (inventory.getAvailableQuantity() <= inventory.getLowStockThreshold()) {
            publish(InventoryEvent.builder()
                    .type(InventoryEvent.Type.LOW_STOCK)
                    .productCode(inventory.getProductCode())
                    .storeId(inventory.getStoreId())
                    .quantity(inventory.getAvailableQuantity())
                    .threshold(inventory.getLowStockThreshold())
                    .occurredAt(LocalDateTime.now())
                    .build());

            // "order from central inventory when low" — the central warehouse system is
            // out of scope for the prototype, so the reorder is only logged
            log.info("Reorder trigger: product {} at {} units (threshold {})",
                    inventory.getProductCode(), inventory.getAvailableQuantity(), inventory.getLowStockThreshold());
        }
    }

    private void publishReservationFailed(InventoryCommand command, String reason) {
        log.warn("Reservation failed for order {}: {}", command.getOrderId(), reason);
        publish(InventoryEvent.builder()
                .type(InventoryEvent.Type.STOCK_RESERVATION_FAILED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .storeId(command.getStoreId())
                .reason(reason)
                .occurredAt(LocalDateTime.now())
                .build());
    }

    private void publish(InventoryEvent event) {
        String key = event.getOrderId() != null ? event.getOrderId() : event.getProductCode();
        kafka.send(Topics.INVENTORY_EVENTS, key, event);
    }
}
