package dev.murad.parley.messageservice.web;

import java.util.List;

/**
 * One page of a single conversation's history, oldest-first within the page
 * (the order it's rendered in), with hasMore telling the client whether an
 * older page still exists - rather than it guessing from whether this page
 * came back shorter than it asked for.
 */
public record HistoryPage(List<MessageView> messages, boolean hasMore) {
}
