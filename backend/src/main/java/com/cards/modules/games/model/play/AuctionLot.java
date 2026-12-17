package com.cards.modules.games.model.play;

import java.util.UUID;

public record AuctionLot(UUID id, String title, String description, String reward, long startPrice, UUID imageId) {}
