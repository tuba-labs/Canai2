package org.tubalabs.canai.integration.notification.matrix.trixnity;

import static de.connect2x.trixnity.client.DefaultModulesKt.createTrixnityBotModuleFactories;
import static de.connect2x.trixnity.client.cryptodriver.vodozemac.VodozemacCryptoDriverModuleKt.vodozemac;
import static kotlin.jvm.JvmClassMappingKt.getKotlinClass;

import de.connect2x.trixnity.client.CryptoDriverModule;
import de.connect2x.trixnity.crypto.driver.CryptoDriver;
import de.connect2x.trixnity.crypto.driver.megolm.GroupSession;
import de.connect2x.trixnity.crypto.driver.megolm.InboundGroupSession;
import de.connect2x.trixnity.crypto.driver.megolm.MegolmFactory;
import de.connect2x.trixnity.crypto.driver.megolm.MegolmMessage;
import de.connect2x.trixnity.crypto.driver.megolm.SessionKey;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.functions.Function0;
import kotlinx.coroutines.BuildersKt;
import org.koin.core.KoinApplication;
import org.koin.core.module.Module;

final class TrixnityBot {
  private static final String PROBE = "Canai Matrix encryption check";

  void verifyEncryption() throws Exception {
    // Resolve only the driver. Creating a logged-in MatrixClient would require device state.
    final KoinApplication bot = KoinApplication.Companion.init();
    try {
      bot.modules(driverModule());
      bot.modules(createTrixnityBotModuleFactories().stream().map(Function0::invoke).toList());
      final CryptoDriver driver = bot.getKoin().get(getKotlinClass(CryptoDriver.class), null, null);
      roundTrip(driver.getMegolm());
    } finally {
      bot.close();
    }
  }

  private Module driverModule() throws InterruptedException {
    final CryptoDriverModule driver = vodozemac(CryptoDriverModule.Companion);
    return BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
        (scope, continuation) -> driver.create(continuation));
  }

  private void roundTrip(MegolmFactory megolm) throws Exception {
    try (final GroupSession sender = megolm.getGroupSession().invoke();
         final SessionKey key = sender.getSessionKey();
         final InboundGroupSession receiver = megolm.getInboundGroupSession().invoke(key);
         final MegolmMessage message = sender.encrypt(PROBE)) {
      if (!PROBE.equals(receiver.decrypt(message).getPlaintext())) {
        throw new IllegalStateException("Matrix encryption check failed");
      }
    }
  }
}
