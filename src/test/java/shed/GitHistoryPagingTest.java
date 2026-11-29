package shed;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class GitHistoryPagingTest {
    @Test void olderCommitsAreRequestedUntilTheRepositoryIsExhausted(){
        var paging=new GitHistoryPaging(20);paging.received(20);assertTrue(paging.older());assertEquals(120,paging.limit());
        paging.received(120);assertTrue(paging.older());assertEquals(220,paging.limit());
        paging.received(183);assertFalse(paging.hasMore());assertFalse(paging.older());assertEquals(220,paging.limit());
    }
    @Test void voidFailureStopsAutomaticRetryUntilAnExplicitRetry(){
        var paging=new GitHistoryPaging(100);paging.failed();assertFalse(paging.older());
        paging.retry();assertTrue(paging.older());assertEquals(200,paging.limit());
    }
}
