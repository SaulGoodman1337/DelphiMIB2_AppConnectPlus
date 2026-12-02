package aacar;

import java.util.Iterator;
import java.util.NoSuchElementException;

/** Read-only iterator over a snapshot array. */
final class ArrayIterator implements Iterator {
    private final Object[] a;
    private int i;

    ArrayIterator(Object[] a) {
        this.a = a;
    }

    public boolean hasNext() {
        return i < a.length;
    }

    public Object next() {
        if (i >= a.length) throw new NoSuchElementException();
        return a[i++];
    }

    public void remove() {
        throw new UnsupportedOperationException();
    }
}
