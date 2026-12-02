package com.fantastic.order.service;

/** One line a client asks for: which product and how many. The price comes from inventory. */
public record OrderLine(long productId, int quantity) {
}
