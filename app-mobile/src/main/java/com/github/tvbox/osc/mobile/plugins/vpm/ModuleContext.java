/* 运行时资源与数据使用模块上下文，页面仍使用宿主主题上下文。 */
package com.github.tvbox.osc.mobile.plugins.vpm;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import java.io.File;

final class ModuleContext extends ContextWrapper {
    private final File data;
    private final String id;
    private final ClassLoader loader;
    private final Resources resources;
    private final File archive;
    private final File resourceArchive;

    ModuleContext(Context host, String id, File archive, File data, ClassLoader loader)
            throws Exception {
        super(host);
        this.id = id;
        this.archive = archive;
        this.resourceArchive = new File(archive.getParentFile(), "assets/runtime-resources.apk");
        this.data = data;
        this.loader = loader;
        data.mkdirs();
        if (Build.VERSION.SDK_INT >= 30) resources = Api30.resources(host, archive, resourceArchive);
        else {
            AssetManager assets = AssetManager.class.getDeclaredConstructor().newInstance();
            int cookie =
                    (Integer)
                            AssetManager.class
                                    .getMethod("addAssetPath", String.class)
                                    .invoke(assets, archive.getPath());
            if (cookie == 0) throw new IllegalStateException("模块资源加载失败");
            if (resourceArchive.isFile() && (Integer) AssetManager.class
                    .getMethod("addAssetPath", String.class).invoke(assets, resourceArchive.getPath()) == 0)
                throw new IllegalStateException("模块运行时资源加载失败");
            resources =
                    new Resources(
                            assets,
                            host.getResources().getDisplayMetrics(),
                            host.getResources().getConfiguration());
        }
    }

    @Override
    public AssetManager getAssets() {
        return resources.getAssets();
    }

    @Override
    public Resources getResources() {
        return resources;
    }

    @Override
    public ClassLoader getClassLoader() {
        return loader;
    }

    @Override public String getPackageResourcePath() {
        // 部分原生引擎需要可随机访问的资源 APK，安装时已与其它资产一起验证及解包。
        return resourceArchive.isFile() ? resourceArchive.getPath() : super.getPackageResourcePath();
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    @Override
    public File getFilesDir() {
        return directory("files");
    }

    @Override
    public File getCacheDir() {
        return directory("cache");
    }

    @Override
    public File getCodeCacheDir() {
        return directory("code_cache");
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return super.getSharedPreferences("module." + id + "." + name, mode);
    }

    private File directory(String name) {
        File file = new File(data, name);
        file.mkdirs();
        return file;
    }

    private static final class Api30 {
        static Resources resources(Context host, File archive, File runtime) throws Exception {
            // 由系统创建独立 Resources，添加模块资源时不修改宿主 AssetManager。
            Resources result =
                    host.createConfigurationContext(new android.content.res.Configuration())
                            .getResources();
            android.content.res.loader.ResourcesLoader loader = new android.content.res.loader.ResourcesLoader();
            add(loader, archive);
            if (runtime.isFile()) add(loader, runtime);
            result.addLoaders(loader);
            return result;
        }
        private static void add(android.content.res.loader.ResourcesLoader loader, File apk) throws Exception {
            try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY)) {
                loader.addProvider(android.content.res.loader.ResourcesProvider.loadFromApk(fd));
            }
        }
    }
}
