package io.github.czcqty.kuaiduiadfilter;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.View;
import android.webkit.WebView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

import static io.github.czcqty.kuaiduiadfilter.Filter.*;

public final class KuaiduiAdFilter extends XposedModule {
    private static final String TARGET = HostBuild.PACKAGE;
    private static final String ACTIVITY = TARGET + ".activity.";
    private static final String MODEL = TARGET + ".common.net.model.v1.";
    private static final String TAG = "Kauxiliary";
    private static final String PREFS = "io.github.czcqty.kuaiduiadfilter.settings";
    private static final String TARGET_CERTIFICATE_SHA256 =
            "9268a7704d64dc95ae8fcbcaa92224d1ef5dca043c94df68ae9c13aec8521e39";
    private final AtomicBoolean packageReady = new AtomicBoolean();
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private boolean mainProcess;
    private boolean homePreparationStarted;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        mainProcess = TARGET.equals(param.getProcessName()) && getApiVersion() >= 102;
        if (!mainProcess) {
            detach();
            return;
        }
        log(Log.INFO, TAG, "Loaded in " + param.getProcessName() + " with " + getFrameworkName()
                + " " + getFrameworkVersion() + " (Xposed API " + getApiVersion() + ")");
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!mainProcess || !TARGET.equals(param.getPackageName()) || !param.isFirstPackage()
                || !packageReady.compareAndSet(false, true)) {
            return;
        }

        ClassLoader loader = param.getClassLoader();
        install("application startup", () -> {
            Method attach = method(loader, TARGET + ".base.BaseApplication", "attachBaseContext",
                    void.class, Context.class);
            hook(attach).intercept(chain -> {
                Object result = chain.proceed();
                Context context = (Context) chain.getArg(0);
                HostBuild build = verifiedBuild(context);
                if (build != null) {
                    installAdHooks(loader, context, build);
                }
                return result;
            });
        });
    }

    private HostBuild verifiedBuild(Context context) {
        try {
            PackageManager packages = context.getPackageManager();
            PackageInfo info = packages.getPackageInfo(TARGET, 0);
            long version = info.getLongVersionCode();
            HostBuild build = HostBuild.find(version);
            if (build == null || !packages.hasSigningCertificate(
                    TARGET, certificateDigest(), PackageManager.CERT_INPUT_SHA256)) {
                log(Log.WARN, TAG, "Unsupported Kuaidui build " + version);
                return null;
            }
            log(Log.INFO, TAG, "Accepted Kuaidui " + info.versionName + " (" + version + ")");
            return build;
        } catch (PackageManager.NameNotFoundException | RuntimeException failure) {
            log(Log.WARN, TAG, "Unable to verify the installed Kuaidui build", failure);
            return null;
        }
    }

    private void installAdHooks(ClassLoader loader, Context context, HostBuild build) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        install("module settings", () -> installSettings(loader, preferences, build));
        install("cold start", () -> installStartup(loader, preferences, build));

        install("configured ad slots", () -> {
            Class<?> adItem = load(loader, MODEL + "InitAdConfig$ListItem$AdlistItem");
            Method lookup = method(loader, build.adSlots, "e", adItem, int.class, int.class);
            hook(lookup).intercept(chain -> {
                int slot = (int) chain.getArg(1);
                Filter filter = Filter.forSlot(slot);
                if (filter != null && filter.enabled(preferences)) {
                    report("Filtered configured ad slot " + slot);
                    return null;
                }
                return chain.proceed();
            });
        });

        install("startup and profile images", () -> {
            Method launchImage = method(loader, build.campaigns, "d", List.class, long.class);
            hook(launchImage).intercept(chain -> {
                if ((long) chain.getArg(0) == 104L && SPLASH.enabled(preferences)) {
                    report("Filtered startup campaign image");
                    return null;
                }
                return chain.proceed();
            });
            Method profileImages = method(loader, build.campaigns, "h", List.class);
            hook(profileImages).intercept(chain -> {
                if (PROFILE.enabled(preferences)) {
                    report("Filtered profile floating campaign");
                    return null;
                }
                return chain.proceed();
            });
        });

        install("advertising popups", () -> {
            Class<?> popup = load(loader, MODEL + "Popwindow$ListItem");
            Method dispatch = method(loader, build.popups, "H", void.class, String.class, popup);
            var nextPopup = getInvoker(method(loader, build.popups, "y", void.class));
            hook(dispatch).intercept(chain -> {
                Object type = chain.getArg(0);
                if (!POPUPS.enabled(preferences) || (!"winImp".equals(type) && !"winAd".equals(type))) {
                    return chain.proceed();
                }
                nextPopup.invoke(chain.getThisObject());
                report("Filtered advertising popup " + type);
                return null;
            });
        });

        install("home feed ad row", () -> {
            Method insert = method(loader, build.feed, "o", void.class);
            hook(insert).intercept(chain -> {
                if (!FEED.enabled(preferences)) return chain.proceed();
                report("Reached home feed ad insertion");
                return null;
            });
        });

        install("profile tab banner", () -> {
            Class<?> adConfig = load(loader, MODEL + "AdConfig");
            Method bind = method(loader, ACTIVITY + "main.widget.TabAdvertisementContainerView",
                    "initData", void.class, adConfig);
            hook(bind).intercept(chain -> {
                if (!PROFILE.enabled(preferences) || chain.getArg(0) == null) {
                    return chain.proceed();
                }
                ((View) chain.getThisObject()).setVisibility(View.GONE);
                report("Filtered profile tab banner configuration");
                return chain.proceed(new Object[]{null});
            });
        });

        install("home floating ad", () -> {
            Class<?> fragment = load(loader, "androidx.fragment.app.Fragment");
            Method show = method(loader, build.floating, "show", void.class, fragment);
            hook(show).intercept(chain -> {
                if (!FLOATING.enabled(preferences)) return chain.proceed();
                ((View) chain.getThisObject()).setVisibility(View.GONE);
                report("Reached home floating ad request");
                return null;
            });
        });

        install("answer detail ad", () -> {
            Method bind = method(loader, build.detail, "setAdData", void.class, List.class);
            hook(bind).intercept(chain -> {
                if (!DETAIL.enabled(preferences)) return chain.proceed();
                if (chain.getArg(0) instanceof List<?> list && !list.isEmpty()) {
                    report("Filtered answer detail ad data");
                }
                ((View) chain.getThisObject()).setVisibility(View.GONE);
                return chain.proceed(new Object[]{Collections.emptyList()});
            });
        });

        install("reward video", () -> installRewardHooks(loader, preferences, build.reward));
    }

    private void installSettings(ClassLoader loader, SharedPreferences preferences, HostBuild build)
            throws ReflectiveOperationException {
        Method settingsPage = method(loader, build.settingsPage, "onCreate", void.class, Bundle.class);
        hook(settingsPage).intercept(chain -> {
            Object result = chain.proceed();
            Activity activity = (Activity) chain.getThisObject();
            if (activity.getIntent().getBooleanExtra(ModuleSettings.EXTRA, false)) {
                ModuleSettings.show(activity, preferences, build);
            }
            return result;
        });
        Method click = method(loader, build.mineFragment, build.menuClick, void.class,
                int.class, int.class, Object.class, View.class);
        hook(click).intercept(chain -> {
            if ((int) chain.getArg(0) != ModuleSettings.MENU_KEY) return chain.proceed();
            ModuleSettings.open((View) chain.getArg(3), build);
            return null;
        });
        Method menu = method(loader, build.menuBuilder, "c", ArrayList.class);
        hook(menu).intercept(chain -> {
            Object result = chain.proceed();
            if (result instanceof List<?> groups) {
                try {
                    ModuleSettings.addEntry(groups);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    report("Unable to add settings entry: " + failure);
                }
            }
            return result;
        });
    }

    private void installStartup(ClassLoader loader, SharedPreferences preferences, HostBuild build)
            throws ReflectiveOperationException {
        Class<?> init = load(loader, ACTIVITY + "init.InitActivity");
        Class<?> coordinator = load(loader, build.coordinator);
        Field startup = field(init, "j0", coordinator);
        Field nextPage = field(coordinator, "d", int.class);
        install("launcher startup scheduling", () ->
                installLauncherStartup(loader, preferences, build, startup, nextPage));
        installEarlyNavigation(loader, preferences, build, startup, nextPage);
    }

    private void installLauncherStartup(ClassLoader loader, SharedPreferences preferences, HostBuild build,
                                        Field startup, Field nextPage)
            throws ReflectiveOperationException {
        String owner = ACTIVITY + "init.InitActivity";
        Method create = method(loader, owner, "onCreate", void.class, Bundle.class);
        Class<?> init = create.getDeclaringClass();
        Field privacyAcceptedAtCreation = field(init, "o0", boolean.class);
        Field startupReady = field(init, "n0", boolean.class);
        Field scheduled = field(init, "m0", boolean.class);
        var start = getInvoker(method(loader, owner, "p", void.class));
        hook(create).intercept(chain -> {
            Object result = chain.proceed();
            Activity activity = (Activity) chain.getThisObject();
            Intent intent = activity.getIntent();
            if (chain.getArg(0) != null || intent == null || !Intent.ACTION_MAIN.equals(intent.getAction())
                    || !intent.hasCategory(Intent.CATEGORY_LAUNCHER) || intent.getData() != null
                    || activity.isFinishing() || !activity.isTaskRoot() || !SPLASH.enabled(preferences)) {
                return result;
            }
            try {
                if (privacyAcceptedAtCreation.getBoolean(activity) && startupReady.getBoolean(activity)
                        && !scheduled.getBoolean(activity)) {
                    // InitActivity.j() normally sets m0 and posts p() to the unattached decor.
                    // Run the same work now, so network and async layout inflation overlap the
                    // first traversal. Leave j() available if the early invocation fails.
                    start.invoke(activity);
                    scheduled.setBoolean(activity, true);
                    report("Started launcher tasks before first traversal");
                    // p() has now selected the next page. Avoid speculative work on onboarding.
                    Object flow = startup.get(activity);
                    if (build == HostBuild.V7130 && Process.is64Bit() && !homePreparationStarted
                            && !activity.isFinishing() && flow != null && nextPage.getInt(flow) == 0) {
                        // Let the launcher attach and dispatch its first traversal before
                        // competing with rendering and the initial network requests.
                        homePreparationStarted = activity.getWindow().getDecorView().post(() -> {
                            if (!activity.isFinishing() && !activity.isDestroyed()) {
                                ForkJoinPool.commonPool().execute(() -> prepareHome(loader));
                            }
                        });
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                log(Log.WARN, TAG, "Unable to schedule launcher startup", failure);
            }
            return result;
        });
    }

    private void prepareHome(ClassLoader loader) {
        // In 1900 the first tab loads Dispatchers.Main via ServiceLoader during layout.
        // Resolve the same singleton on a worker while the host's requests are in flight.
        try {
            Class.forName("a60.u", true, loader);
        } catch (ClassNotFoundException | RuntimeException | LinkageError failure) {
            log(Log.WARN, TAG, "Main dispatcher preparation unavailable", failure);
        }
        // Only resolve the provider. The host still creates and draws its WebView on the UI thread.
        try {
            WebView.getWebViewClassLoader();
        } catch (RuntimeException | LinkageError failure) {
            log(Log.WARN, TAG, "WebView provider unavailable", failure);
        }
    }

    private void installEarlyNavigation(ClassLoader loader, SharedPreferences preferences, HostBuild build,
                                        Field startup, Field nextPage)
            throws ReflectiveOperationException {
        // At this point the host has processed its startup eligibility response. The normal
        // home route does not use experiment values, so its refresh can finish in the background.
        Class<?> init = startup.getDeclaringClass();
        Field configReady = field(startup.getType(), "f", boolean.class);
        var goNext = getInvoker(method(loader, build.coordinator, "i", void.class));
        Method checked = method(loader, build.startupCheck, "c", void.class,
                WeakReference.class, load(loader, "com.baidu.homework.base.Callback"));
        hook(checked).intercept(chain -> {
            Object result = chain.proceed();
            if (chain.getArg(1) == null || !(chain.getArg(0) instanceof WeakReference<?> reference)
                    || !(reference.get() instanceof Activity activity) || !init.isInstance(activity)
                    || !SPLASH.enabled(preferences)) {
                return result;
            }
            Runnable navigate = () -> {
                try {
                    Object flow = startup.get(activity);
                    if (!activity.isFinishing() && !activity.isDestroyed() && flow != null
                            && nextPage.getInt(flow) == 0 && !configReady.getBoolean(flow)) {
                        // The host checks eligibility here and guards against a second home launch.
                        goNext.invoke(flow);
                    }
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    log(Log.WARN, TAG, "Early home navigation unavailable", failure);
                }
            };
            View decor = activity.getWindow().getDecorView();
            if (Looper.myLooper() == Looper.getMainLooper() && decor.isAttachedToWindow()) {
                navigate.run();
            } else {
                decor.post(navigate);
            }
            return result;
        });
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }

    private void installRewardHooks(ClassLoader loader, SharedPreferences preferences, String manager)
            throws ReflectiveOperationException {
        Method request = method(loader, manager, "d", void.class);
        var close = getInvoker(method(loader, manager, "onAdClosed", void.class));
        Handler mainHandler = new Handler(Looper.getMainLooper());
        hook(request).intercept(chain -> {
            if (!REWARD.enabled(preferences)) {
                report("Reward video allowed by preference");
                return chain.proceed();
            }
            Object requestManager = chain.getThisObject();
            // The app delivers the closed-without-reward result through its own listener.
            if (!mainHandler.post(() -> {
                try {
                    close.invoke(requestManager);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    log(Log.WARN, TAG, "Reward video close callback failed", failure);
                }
            })) {
                return chain.proceed();
            }
            report("Filtered reward video request");
            return null;
        });
    }

    private static byte[] certificateDigest() {
        byte[] digest = new byte[32];
        for (int i = 0; i < digest.length; i++) {
            int offset = i * 2;
            digest[i] = (byte) Integer.parseInt(TARGET_CERTIFICATE_SHA256.substring(offset, offset + 2), 16);
        }
        return digest;
    }

    private static Class<?> load(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Method method(ClassLoader loader, String owner, String name, Class<?> result,
                                 Class<?>... args) throws ReflectiveOperationException {
        Method method = load(loader, owner).getDeclaredMethod(name, args);
        if (method.getReturnType() != result) {
            throw new NoSuchMethodException(owner + "." + name + " has an unexpected return type");
        }
        return method;
    }

    private void install(String label, HookInstallation work) {
        try {
            work.install();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            log(Log.WARN, TAG, "Skipped " + label + ": " + failure);
        }
    }

    private void report(String message) {
        if (reported.add(message)) {
            log(Log.INFO, TAG, message);
        }
    }

    @FunctionalInterface
    private interface HookInstallation {
        void install() throws ReflectiveOperationException;
    }
}
