/*
 * Copyright 2026 Google Inc.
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

import com.google.common.base.Function;
import com.google.common.base.Optional;
import com.google.common.collect.ImmutableList;
import com.google.testing.junit.testparameterinjector.junit5.TestParameterInjectorSharedUtils.JavaCompatibilityExecutable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Functionality for the TestParameterInjector implementation that can only be implemented using
 * Kotlin. See {@code KotlinHooksForTestParameterInjectorImpl} for the implementation.
 *
 * <p>Note that this interface is written in Java (as opposed to Kotlin) because its signatures
 * refer to package-private Java types, which internal Kotlin declarations may not expose (see
 * https://youtrack.jetbrains.com/issue/KTLC-271).
 */
interface KotlinHooksForTestParameterInjector {

  /**
   * Returns the Java constructors corresponding to the Kotlin constructors of {@code clazz}, if
   * they can be determined.
   *
   * <p>Returns only public/internal constructors if any exist or if {@code
   * allowNonPublicConstructor} is false; otherwise returns all constructors.
   */
  Optional<ImmutableList<Constructor<?>>> getConstructors(
      Class<?> clazz, boolean allowNonPublicConstructor);

  /**
   * Returns all Java constructors corresponding to the Kotlin constructors of {@code clazz}
   * (regardless of visibility), if they can be determined.
   */
  Optional<ImmutableList<Constructor<?>>> getAllConstructors(Class<?> clazz);

  /** Returns the parameter names of the given Kotlin executable, if they can be determined. */
  Optional<ImmutableList<String>> getParameterNames(JavaCompatibilityExecutable executable);

  /**
   * Returns whether the given Kotlin executable has at least one parameter with a default value.
   */
  boolean hasOptionalParameters(JavaCompatibilityExecutable executable);

  /**
   * Returns all combinations of test parameter values for the given executable.
   *
   * <p>Every element of the returned list contains exactly one value for each parameter of {@code
   * executable}, in declaration order. The default value of a parameter is evaluated once for every
   * combination of the parameters that precede it, which is what allows a default value to depend
   * on those earlier parameters.
   */
  ImmutableList<ImmutableList<IndexedTestParameterValue>> extractValueCombinations(
      @Nullable Object testInstance,
      JavaCompatibilityExecutable executable,
      Function<Integer, Optional<ImmutableList<TestParameterValue>>> getExplicitValuesByIndex,
      Function<Integer, ImmutableList<TestParameterValue>> getImplicitValuesByIndex);

  /**
   * Adapts parameter values for invoking the given Kotlin executable via Java reflection.
   *
   * <p>For parameters whose Kotlin type is a {@code @JvmInline value class} that is unboxed in the
   * JVM signature, any boxed value-class instance is unboxed via {@code unbox-impl()}. For Kotlin
   * synthetic constructors that take a trailing {@code DefaultConstructorMarker}, a {@code null}
   * marker argument is appended.
   */
  List<Object> adaptParametersForJvmCall(
      JavaCompatibilityExecutable executable, List<Object> parameterValues);

  /**
   * Adapts a value for setting on the given Kotlin field via Java reflection.
   *
   * <p>If the field's Kotlin property type is a {@code @JvmInline value class} that is unboxed in
   * the JVM field type, any boxed value-class instance is unboxed via {@code unbox-impl()}.
   */
  @Nullable
  Object adaptFieldValueForJvmSet(Field field, @Nullable Object value);

  /**
   * Returns the method name to display in JUnit test names and messages for {@code method} when run
   * as part of {@code testClass}.
   *
   * <p>Strips the {@code -<7-char-hash>} mangling suffix appended by {@code kotlinc} for methods
   * taking {@code @JvmInline value class} parameters, unless doing so would collide with another
   * test method in {@code testClass}.
   */
  String getDisplayMethodName(Method method, Class<?> testClass);
}
