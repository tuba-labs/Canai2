package org.tubalabs.canai.architecture;

import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.junit.LocationProvider;
import java.net.URL;
import java.util.Set;
import org.tubalabs.canai.CanaiApplication;

final class ProductionClasses implements LocationProvider {
  @Override
  public Set<Location> get(Class<?> testClass) {
    final URL location = CanaiApplication.class.getProtectionDomain().getCodeSource().getLocation();
    return Set.of(Location.of(location));
  }
}
