package com.example.casting_receiver.app

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.casting_receiver.BuildConfig
import com.example.casting_receiver.di.allModules
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

class ReceiverApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            if (BuildConfig.DEBUG) androidLogger(Level.INFO)
            androidContext(this@ReceiverApplication)
            modules(allModules)
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(get<ReceiverLifecycleObserver>())
    }
}
