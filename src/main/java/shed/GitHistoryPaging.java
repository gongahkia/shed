package shed;

/** Retains one graph prefix so lane geometry remains consistent as older commits arrive. */
final class GitHistoryPaging {
    private int limit;
    private boolean more = true;
    GitHistoryPaging(int initial) { limit = Math.max(1, initial); }
    int limit() { return limit; }
    boolean hasMore() { return more; }
    void received(int count) { more = count >= limit; }
    void failed() { more = false; }
    boolean older() {
        if (!more || limit == Integer.MAX_VALUE) return false;
        limit = (int)Math.min(Integer.MAX_VALUE, (long)limit + 100);return true;
    }
    void retry() { more = true; }
}
