package android.webkit;

/** WebResourceError has a package-private constructor in the Android API. */
public final class TestWebResourceError extends WebResourceError {
    private final int code;

    public TestWebResourceError(int code) {
        this.code = code;
    }

    @Override
    public int getErrorCode() {
        return code;
    }

    @Override
    public CharSequence getDescription() {
        return "Test load error";
    }
}
