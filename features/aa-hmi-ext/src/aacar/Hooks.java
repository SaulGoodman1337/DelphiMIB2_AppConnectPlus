package aacar;

/** Entry points for other components of the HMI extension (aanotif). */
public final class Hooks {
    private Hooks() {
    }

    /** Content of a dynamic phone menu list (@msg / @queue) changed: rebuild on the next aacar pass. */
    public static void listsChanged() {
        PhoneList.dirtyMenu = true;
        PhoneList.dirty = true;
    }
}
