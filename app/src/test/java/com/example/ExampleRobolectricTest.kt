package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("AmarGuard", appName)
  }

  @Test
  fun `application initializes FirebaseApp and required auth resources without crashing`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertTrue("FirebaseApp should be initialized on app startup", FirebaseApp.getApps(context).isNotEmpty())
    assertNotNull("FirebaseAuth should resolve cleanly", FirebaseAuth.getInstance())
    assertTrue(
      "firestore_database_id should be non-blank",
      context.getString(R.string.firestore_database_id).isNotBlank()
    )
    assertTrue(
      "default_web_client_id should be non-blank",
      context.getString(R.string.default_web_client_id).isNotBlank()
    )
  }
}
