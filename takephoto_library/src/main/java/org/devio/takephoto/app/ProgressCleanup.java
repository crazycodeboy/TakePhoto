package org.devio.takephoto.app;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

/** Observe only while a compression dialog is visible, including on plain Activity hosts. */
final class ProgressCleanup extends FragmentManager.FragmentLifecycleCallbacks
    implements Application.ActivityLifecycleCallbacks {
    private final Activity owner;
    private final Fragment fragment;
    private final FragmentManager manager;
    private final Runnable release;

    ProgressCleanup(Activity owner, Fragment fragment, Runnable release) {
        this.owner = owner;
        this.fragment = fragment;
        this.release = release;
        manager = fragment == null ? null : fragment.getParentFragmentManager();
        if (manager != null) manager.registerFragmentLifecycleCallbacks(this, false);
        owner.getApplication().registerActivityLifecycleCallbacks(this);
    }

    void unregister() {
        owner.getApplication().unregisterActivityLifecycleCallbacks(this);
        if (manager != null) manager.unregisterFragmentLifecycleCallbacks(this);
    }

    @Override public void onActivityStopped(Activity activity) {
        if (activity == owner && activity.isFinishing()) release.run();
    }

    @Override public void onActivityDestroyed(Activity activity) {
        if (activity == owner) release.run();
    }

    @Override public void onFragmentViewDestroyed(FragmentManager fm, Fragment f) {
        if (f == fragment) release.run();
    }

    @Override public void onFragmentDetached(FragmentManager fm, Fragment f) {
        if (f == fragment) release.run();
    }

    @Override public void onActivityCreated(Activity a, Bundle state) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityResumed(Activity a) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
}
