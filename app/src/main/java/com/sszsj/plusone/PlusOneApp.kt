package com.sszsj.plusone

import android.app.Application

/**
 * 依赖都在 [com.sszsj.plusone.di.ServiceLocator] 里惰性创建，
 * Application 只保留一个明确的空实现，避免"两个入口各自初始化"的歧义。
 */
class PlusOneApp : Application()
