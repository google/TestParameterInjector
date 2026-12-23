/*
 * Copyright 2023 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.testing.junit.testparameterinjector.junit5;

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.Iterables.getOnlyElement;

import com.google.auto.value.AutoValue;
import com.google.common.base.Optional;
import com.google.common.collect.FluentIterable;
import com.google.common.collect.ImmutableList;
import java.lang.reflect.Constructor;

/** Internal utility methods for the test runner and method processors. */
@SuppressWarnings("KotlinInternal")
final class TestParameterInjectorInternalUtils {

  static Constructor<?> getOnlyConstructor(Class<?> testClass) {
    return getOnlyConstructorInternal(testClass, /* allowNonPublicConstructor= */ true);
  }

  /**
   * Returns all declared non-synthetic constructors of {@code clazz} (or Kotlin constructors when
   * synthetic Kotlin constructors are present).
   */
  static ImmutableList<Constructor<?>> getAllConstructors(Class<?> clazz) {
    ImmutableList<Constructor<?>> constructors =
        ImmutableList.copyOf(clazz.getDeclaredConstructors());
    if (isKotlinClass(clazz) && hasSyntheticKotlinConstructor(constructors)) {
      Optional<ImmutableList<Constructor<?>>> maybeKotlinConstructors =
          KotlinHooksForTestParameterInjectorImpl.INSTANCE.getAllConstructors(clazz);
      if (maybeKotlinConstructors.isPresent()) {
        return maybeKotlinConstructors.get();
      }
    }
    return FluentIterable.from(constructors).filter(c -> !c.isSynthetic()).toList();
  }

  static void validateOnlyOneConstructor(Class<?> testClass, boolean allowNonPublicConstructor) {
    Constructor<?> unused = getOnlyConstructorInternal(testClass, allowNonPublicConstructor);
  }

  /**
   * Return the only public constructor of the given test class. If there is none, return the only
   * constructor.
   *
   * <p>Normally, there should be exactly one constructor (public or other), but some frameworks
   * introduce an extra non-public constructor (see
   * https://github.com/google/TestParameterInjector/issues/40).
   */
  private static Constructor<?> getOnlyConstructorInternal(
      Class<?> testClass, boolean allowNonPublicConstructor) {
    ImmutableList<Constructor<?>> constructors = ImmutableList.copyOf(testClass.getConstructors());

    if (allowNonPublicConstructor && constructors.isEmpty()) {
      // There are no public constructors. This is likely a JUnit5 test, so we should take the only
      // non-public constructor instead.
      constructors = ImmutableList.copyOf(testClass.getDeclaredConstructors());
    }

    if (isKotlinClass(testClass) && hasSyntheticKotlinConstructor(constructors)) {
      Optional<ImmutableList<Constructor<?>>> maybeKotlinConstructors =
          KotlinHooksForTestParameterInjectorImpl.INSTANCE.getConstructors(
              testClass, allowNonPublicConstructor);
      if (maybeKotlinConstructors.isPresent()) {
        ImmutableList<Constructor<?>> kotlinConstructors = maybeKotlinConstructors.get();
        checkState(
            kotlinConstructors.size() == 1,
            "%s: Expected exactly one constructor, but got %s",
            testClass.getSimpleName(),
            kotlinConstructors);
        return getOnlyElement(kotlinConstructors);
      }
    }

    constructors =
        FluentIterable.from(constructors)
            .filter(c ->
                // Filter out synthetic constructors introduced by the compiler. This is a
                // fix to cope with an extra Kotlin-introduced constructor when it has default
                // parameter values (with a bit mask and a DefaultConstructorMarker).
                !c.isSynthetic())
            .toList();

    if (constructors.size() == 2 && isKotlinClass(testClass)) {
      // Kotlin hack: If a constructor has only parameters with default values, then there will be
      // two public constructors: one with the parameters and one with no parameters. We only care
      // about the former one. See b/463217659.
      constructors =
          FluentIterable.from(constructors).filter(c -> c.getParameterTypes().length > 0).toList();
    }

    checkState(
        constructors.size() == 1,
        "%s: Expected exactly one constructor, but got %s",
        testClass.getSimpleName(),
        constructors);
    return getOnlyElement(constructors);
  }

  private static boolean hasSyntheticKotlinConstructor(ImmutableList<Constructor<?>> constructors) {
    return FluentIterable.from(constructors)
        .anyMatch(TestParameterInjectorSharedUtils::hasTrailingKotlinDefaultConstructorMarker);
  }

  static boolean isKotlinClass(Class<?> clazz) {
    return FluentIterable.from(clazz.getDeclaredAnnotations())
        .anyMatch(annotation -> annotation.annotationType().getName().equals("kotlin.Metadata"));
  }

  private TestParameterInjectorInternalUtils() {}

  /**
   * Cache key for values that are calculated for a test method or constructor of a test class.
   *
   * <p>The test class is part of the key because a method that is inherited from a base class can
   * be run by multiple test classes, and its parameter values can depend on the class that runs it.
   */
  @AutoValue
  abstract static class ExecutableAndTestClass {
    /** The {@link java.lang.reflect.Method} or {@link Constructor}. */
    abstract Object executable();

    abstract Class<?> testClass();

    static ExecutableAndTestClass create(Object executable, Class<?> testClass) {
      return new AutoValue_TestParameterInjectorInternalUtils_ExecutableAndTestClass(
          executable, testClass);
    }
  }
}
