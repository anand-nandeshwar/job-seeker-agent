package com.jobseeker.ai;

import java.util.concurrent.atomic.AtomicLong;

/** Counts use since the last start. It outlives a change of provider, so changing settings cannot reset the limit. */
class Meter {
    final AtomicLong input = new AtomicLong();
    final AtomicLong output = new AtomicLong();
    final AtomicLong searches = new AtomicLong();

    void restart() {
        input.set(0);
        output.set(0);
        searches.set(0);
    }
}
