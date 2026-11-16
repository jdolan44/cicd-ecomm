package com.fantastic.order.entity;

/** Life cycle of an order: placed as PENDING, then confirmed, rejected or cancelled. */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    REJECTED,
    CANCELLED
}
