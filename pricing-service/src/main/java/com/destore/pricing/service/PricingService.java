package com.destore.pricing.service;

import com.destore.messaging.OrderLine;
import com.destore.messaging.PricingCommand;
import com.destore.messaging.PricingEvent;
import com.destore.messaging.Topics;
import com.destore.pricing.dto.*;
import com.destore.pricing.entity.Product;
import com.destore.pricing.entity.Promotion;
import com.destore.pricing.entity.PromotionType;
import com.destore.pricing.repository.CustomerTierViewRepository;
import com.destore.pricing.repository.ProductRepository;
import com.destore.pricing.repository.PromotionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class PricingService {

    private final ProductRepository productRepository;
    private final PromotionRepository promotionRepository;
    private final CustomerTierViewRepository customerTiers;
    private final KafkaTemplate<String, Object> kafka;

    @Value("${pricing.delivery.base-charge:4.99}")
    private BigDecimal baseDeliveryCharge;

    @Value("${pricing.delivery.free-over:50.00}")
    private BigDecimal freeDeliveryThreshold;

    @Value("${pricing.delivery.free-for-tiers:GOLD,PLATINUM}")
    private String freeDeliveryTiers;

    // ---------------------------------------------------------------- products

    @Transactional
    public Product createProduct(ProductRequest request) {
        if (productRepository.existsByProductCode(request.getProductCode())) {
            throw new com.destore.exception.DuplicateResourceException("Product", request.getProductCode());
        }

        Product product = Product.builder()
                .productCode(request.getProductCode())
                .productName(request.getProductName())
                .basePrice(request.getBasePrice())
                .build();

        Product saved = productRepository.save(product);
        log.info("Created product: {}", saved.getProductCode());
        return saved;
    }

    public Product getProduct(String productCode) {
        return productRepository.findByProductCode(productCode)
                .orElseThrow(() -> new com.destore.exception.ResourceNotFoundException("Product", productCode));
    }

    public List<Product> getAllProducts() {
        return productRepository.findAll();
    }

    @Transactional
    public Product updateProduct(String productCode, ProductRequest request) {
        Product product = getProduct(productCode);

        if (request.getProductName() != null) {
            product.setProductName(request.getProductName());
        }
        if (request.getBasePrice() != null) {
            product.setBasePrice(request.getBasePrice());
        }

        Product updated = productRepository.save(product);
        log.info("Updated product: {}", updated.getProductCode());
        return updated;
    }

    @Transactional
    public void deleteProduct(String productCode) {
        productRepository.delete(getProduct(productCode));
        log.info("Deleted product: {}", productCode);
    }

    public List<Product> searchProducts(String query) {
        if (query == null || query.trim().isEmpty()) {
            return getAllProducts();
        }

        String searchTerm = query.toLowerCase();
        return productRepository.findAll().stream()
                .filter(p -> p.getProductName().toLowerCase().contains(searchTerm)
                        || p.getProductCode().toLowerCase().contains(searchTerm))
                .toList();
    }

    // ---------------------------------------------------------------- promotions

    @Transactional
    public Promotion createPromotion(PromotionRequest request) {
        if (promotionRepository.findByPromotionCode(request.getPromotionCode()).isPresent()) {
            throw new com.destore.exception.DuplicateResourceException("Promotion", request.getPromotionCode());
        }

        if (request.getStartDate() != null && request.getEndDate() != null
                && request.getStartDate().isAfter(request.getEndDate())) {
            throw new com.destore.exception.InvalidRequestException("Start date cannot be after end date");
        }

        validatePromotionType(request.getPromotionType());

        String productsString = request.getApplicableProducts() != null
                ? String.join(",", request.getApplicableProducts())
                : "";

        Promotion promotion = Promotion.builder()
                .promotionCode(request.getPromotionCode())
                .promotionName(request.getPromotionName())
                .promotionType(request.getPromotionType())
                // BOGOF, 3-for-2 and free delivery are all quantity rules, not amounts
                .discountValue(null)
                .applicableProducts(productsString)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .active(true)
                .build();

        Promotion saved = promotionRepository.save(promotion);
        log.info("Created promotion: {}", saved.getPromotionCode());
        return saved;
    }

    public List<Promotion> getActivePromotions() {
        LocalDate today = LocalDate.now();
        return promotionRepository
                .findByActiveTrueAndStartDateLessThanEqualAndEndDateGreaterThanEqual(today, today);
    }

    // ---------------------------------------------------------------- pricing

    public PriceCalculationResponse calculatePrice(PriceCalculationRequest request) {
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        List<String> appliedPromotions = new ArrayList<>();
        List<PriceCalculationResponse.ItemBreakdown> itemBreakdowns = new ArrayList<>();
        boolean freeDeliveryPromotion = false;

        List<Promotion> activePromotions = getActivePromotions();

        for (PriceCalculationRequest.Item item : request.getItems()) {
            Product product = getProduct(item.getProductCode());
            BigDecimal itemSubtotal = product.getBasePrice().multiply(BigDecimal.valueOf(item.getQuantity()));
            subtotal = subtotal.add(itemSubtotal);

            BigDecimal itemDiscount = BigDecimal.ZERO;

            for (Promotion promo : activePromotions) {
                if (!isProductApplicable(promo, item.getProductCode())) {
                    continue;
                }

                if (promo.getPromotionType() == PromotionType.FREE_DELIVERY) {
                    freeDeliveryPromotion = true;
                } else {
                    itemDiscount = itemDiscount.add(
                            calculatePromotionDiscount(promo, item.getQuantity(), product.getBasePrice()));
                }

                if (!appliedPromotions.contains(promo.getPromotionCode())) {
                    appliedPromotions.add(promo.getPromotionCode());
                }
            }

            totalDiscount = totalDiscount.add(itemDiscount);

            itemBreakdowns.add(PriceCalculationResponse.ItemBreakdown.builder()
                    .productCode(item.getProductCode())
                    .quantity(item.getQuantity())
                    .unitPrice(product.getBasePrice())
                    .subtotal(itemSubtotal)
                    .discount(itemDiscount)
                    .total(itemSubtotal.subtract(itemDiscount))
                    .build());
        }

        BigDecimal goodsTotal = subtotal.subtract(totalDiscount);
        String tier = tierOf(request.getCustomerId());
        BigDecimal delivery = deliveryCharge(goodsTotal, tier, freeDeliveryPromotion);

        return PriceCalculationResponse.builder()
                .subtotal(subtotal)
                .promotionalDiscount(totalDiscount)
                .finalTotal(goodsTotal)
                .deliveryCharge(delivery)
                .grandTotal(goodsTotal.add(delivery))
                .customerTier(tier)
                .appliedPromotions(appliedPromotions)
                .itemBreakdown(itemBreakdowns)
                .build();
    }

    /**
     * Delivery is free over the basket threshold, on a free-delivery promotion, or as a
     * standing perk of the upper loyalty tiers.
     */
    BigDecimal deliveryCharge(BigDecimal goodsTotal, String tier, boolean freeDeliveryPromotion) {
        if (freeDeliveryPromotion) {
            return BigDecimal.ZERO;
        }
        if (goodsTotal.compareTo(freeDeliveryThreshold) >= 0) {
            return BigDecimal.ZERO;
        }
        if (tier != null && Set.of(freeDeliveryTiers.split(",")).contains(tier)) {
            return BigDecimal.ZERO;
        }
        return baseDeliveryCharge;
    }

    // ---------------------------------------------------------------- saga step

    /**
     * Saga step 1. Prices the basket and replies on the pricing event topic; an unknown
     * product fails the step before any stock is touched.
     */
    public void quoteForOrder(PricingCommand command) {
        try {
            PriceCalculationRequest request = PriceCalculationRequest.builder()
                    .customerId(command.getCustomerId())
                    .items(command.getLines().stream()
                            .map(line -> PriceCalculationRequest.Item.builder()
                                    .productCode(line.getProductCode())
                                    .quantity(line.getQuantity())
                                    .build())
                            .toList())
                    .build();

            PriceCalculationResponse quote = calculatePrice(request);

            List<OrderLine> pricedLines = quote.getItemBreakdown().stream()
                    .map(item -> OrderLine.builder()
                            .productCode(item.getProductCode())
                            .productName(getProduct(item.getProductCode()).getProductName())
                            .quantity(item.getQuantity())
                            .unitPrice(item.getUnitPrice())
                            .build())
                    .toList();

            publish(PricingEvent.builder()
                    .type(PricingEvent.Type.PRICE_QUOTED)
                    .sagaId(command.getSagaId())
                    .orderId(command.getOrderId())
                    .lines(pricedLines)
                    .subtotal(quote.getSubtotal())
                    .discount(quote.getPromotionalDiscount())
                    .deliveryCharge(quote.getDeliveryCharge())
                    .total(quote.getGrandTotal())
                    .appliedPromotions(quote.getAppliedPromotions())
                    .occurredAt(LocalDateTime.now())
                    .build());

            log.info("Quoted order {} at {} (delivery {})",
                    command.getOrderId(), quote.getGrandTotal(), quote.getDeliveryCharge());

        } catch (RuntimeException ex) {
            log.warn("Could not quote order {}: {}", command.getOrderId(), ex.getMessage());
            publish(PricingEvent.builder()
                    .type(PricingEvent.Type.PRICE_QUOTE_FAILED)
                    .sagaId(command.getSagaId())
                    .orderId(command.getOrderId())
                    .reason(ex.getMessage())
                    .occurredAt(LocalDateTime.now())
                    .build());
        }
    }

    // ---------------------------------------------------------------- internals

    private String tierOf(String customerId) {
        if (customerId == null || customerId.isBlank()) {
            return null;
        }
        return customerTiers.findById(customerId).map(view -> view.getTier()).orElse(null);
    }

    private boolean isProductApplicable(Promotion promo, String productCode) {
        if (promo.getApplicableProducts() == null || promo.getApplicableProducts().isEmpty()) {
            return false;
        }
        return Arrays.asList(promo.getApplicableProducts().split(",")).contains(productCode);
    }

    private BigDecimal calculatePromotionDiscount(Promotion promo, int quantity, BigDecimal unitPrice) {
        return switch (promo.getPromotionType()) {
            // every second unit is free
            case BOGO -> unitPrice.multiply(BigDecimal.valueOf(quantity / 2));
            // cheapest of every three is free
            case THREE_FOR_TWO -> unitPrice.multiply(BigDecimal.valueOf(quantity / 3));
            case FREE_DELIVERY -> BigDecimal.ZERO;
        };
    }

    private void validatePromotionType(PromotionType type) {
        if (type == null) {
            throw new com.destore.exception.InvalidRequestException("Promotion type is required");
        }
    }

    private void publish(PricingEvent event) {
        kafka.send(Topics.PRICING_EVENTS, event.getOrderId(), event);
    }
}
