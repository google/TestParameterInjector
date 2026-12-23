/*
 * Copyright 2025 Google Inc.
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

package com.google.testing.junit.testparameterinjector.junit5

import com.google.common.base.Defaults
import com.google.common.base.Function
import com.google.common.base.Optional
import com.google.common.cache.Cache
import com.google.common.cache.CacheBuilder
import com.google.common.cache.CacheLoader
import com.google.common.cache.LoadingCache
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ExecutionError
import com.google.common.util.concurrent.UncheckedExecutionException
import com.google.testing.junit.testparameterinjector.junit5.TestParameterInjectorSharedUtils.JavaCompatibilityExecutable
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ExecutionException
import kotlin.jvm.java
import kotlin.jvm.kotlin
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.KProperty
import kotlin.reflect.KType
import kotlin.reflect.KVisibility
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.jvm.isAccessible
import kotlin.reflect.jvm.javaConstructor
import kotlin.reflect.jvm.javaField
import kotlin.reflect.jvm.javaMethod

/**
 * Helper functions for the TestParameterInjector implementation, providing functionality that can
 * only be implemented using Kotlin.
 */
// Only marking as internal for the open source version because the Google version is built in
// separate build targets.
//
// The implementation is delegated to a private object because the
// KotlinHooksForTestParameterInjector signatures contain package-private Java types, which internal
// declarations may not expose (see https://youtrack.jetbrains.com/issue/KTLC-271).
internal object KotlinHooksForTestParameterInjectorImpl :
  KotlinHooksForTestParameterInjector by KotlinHooksImpl

private object KotlinHooksImpl : KotlinHooksForTestParameterInjector {

  private val classConstructorsCache: Cache<Class<*>, Optional<ClassConstructors>> =
    CacheBuilder.newBuilder().maximumSize(1000).build()

  private val jvmCallAdapterCache: Cache<Any, JvmCallAdapter> =
    CacheBuilder.newBuilder().maximumSize(1000).build()

  private val fieldUnboxerCache: LoadingCache<Field, Optional<ValueClassUnboxer>> =
    CacheBuilder.newBuilder()
      .maximumSize(1000)
      .build(
        object : CacheLoader<Field, Optional<ValueClassUnboxer>>() {
          override fun load(field: Field): Optional<ValueClassUnboxer> {
            return try {
              val property = fieldToProperty(field) ?: return Optional.absent()
              Optional.fromNullable(createUnboxerIfNeeded(property.returnType, field.type))
            } catch (e: LinkageError) {
              // Rethrow NoClassDefFoundError and similar linkage errors. We don't want to swallow
              // these.
              throw e
            } catch (_: Error) {
              // For some Android classes, kotlin reflection fails because of a Kotlin-internal
              // consistency check. This is a workaround to avoid breaking these tests.
              Optional.absent()
            }
          }
        }
      )

  override fun getConstructors(
    clazz: Class<*>,
    allowNonPublicConstructor: Boolean,
  ): Optional<ImmutableList<Constructor<*>>> {
    val maybeClassConstructors =
      classConstructorsCache.get(clazz) { computeClassConstructors(clazz) }
    if (!maybeClassConstructors.isPresent) {
      return Optional.absent()
    }
    val classConstructors = maybeClassConstructors.get()
    return if (classConstructors.publicConstructors.isNotEmpty() || !allowNonPublicConstructor) {
      Optional.of(classConstructors.publicConstructors)
    } else {
      Optional.of(classConstructors.allConstructors)
    }
  }

  override fun getAllConstructors(clazz: Class<*>): Optional<ImmutableList<Constructor<*>>> {
    val maybeClassConstructors =
      classConstructorsCache.get(clazz) { computeClassConstructors(clazz) }
    return if (maybeClassConstructors.isPresent) {
      Optional.of(maybeClassConstructors.get().allConstructors)
    } else {
      Optional.absent()
    }
  }

  private fun computeClassConstructors(clazz: Class<*>): Optional<ClassConstructors> {
    return try {
      val publicConstructors = ImmutableList.builder<Constructor<*>>()
      val allConstructors = ImmutableList.builder<Constructor<*>>()
      for (kotlinConstructor in clazz.kotlin.constructors) {
        val javaConstructor = kotlinConstructor.javaConstructor ?: continue
        allConstructors.add(javaConstructor)
        if (
          kotlinConstructor.visibility != KVisibility.PRIVATE &&
            kotlinConstructor.visibility != KVisibility.PROTECTED &&
            Modifier.isPublic(javaConstructor.modifiers)
        ) {
          publicConstructors.add(javaConstructor)
        }
      }
      Optional.of(ClassConstructors(publicConstructors.build(), allConstructors.build()))
    } catch (e: LinkageError) {
      // Rethrow NoClassDefFoundError and similar linkage errors. We don't want to swallow these.
      throw e
    } catch (_: Error) {
      // For some Android classes, kotlin reflection fails because of a Kotlin-internal
      // consistency check. This is a workaround to avoid breaking these tests.
      Optional.absent()
    }
  }

  override fun getParameterNames(
    executable: JavaCompatibilityExecutable
  ): Optional<ImmutableList<String>> {
    return try {
      Optional.of(
        ImmutableList.copyOf(executableToFunction(executable).parameters.mapNotNull { it.name })
      )
    } catch (_: GetJavaExecutableFailureException) {
      // For some Android methods, kFunction.javaMethod fails because of a Kotlin-internal
      // consistency check. This is a workaround to avoid breaking these tests.
      Optional.absent()
    }
  }

  override fun hasOptionalParameters(executable: JavaCompatibilityExecutable): Boolean {
    return try {
      executableToFunction(executable).parameters.any {
        it.kind == KParameter.Kind.VALUE && it.isOptional
      }
    } catch (_: GetJavaExecutableFailureException) {
      // For some Android methods, kFunction.javaMethod fails because of a Kotlin-internal
      // consistency check. This is a workaround to avoid breaking these tests.
      false
    }
  }

  override fun extractValueCombinations(
    testInstance: Any?,
    executable: JavaCompatibilityExecutable,
    getExplicitValuesByIndex: Function<Int, Optional<ImmutableList<TestParameterValue>>>,
    getImplicitValuesByIndex: Function<Int, ImmutableList<TestParameterValue>>,
  ): ImmutableList<ImmutableList<IndexedTestParameterValue>> {
    val function = executableToFunction(executable)
    val functionDescription = executable.humanReadableNameSummary
    val parameters = function.parameters.filter { it.kind == KParameter.Kind.VALUE }
    val jvmParameterTypes = executable.parameterTypes

    // Sanity check
    require(parameters.size == jvmParameterTypes.size) {
      ("$functionDescription: Number of parameters don't match: kotlinParameters=$parameters," +
        " javaParameterTypes=${jvmParameterTypes.toList()}, function=$function")
    }

    val jvmParameterTypeByParam: Map<KParameter, Class<*>> =
      parameters.zip(jvmParameterTypes).toMap()

    for ((index, parameter) in parameters.withIndex()) {
      require(!parameter.isOptional || !getExplicitValuesByIndex.apply(index).isPresent) {
        "$functionDescription: @TestParameter annotation found on " +
          "${parameter.name} with specified value and a default value, which is not " +
          "allowed: parameter=$parameter"
      }
    }

    // The values of the parameters without a default value. These never depend on other parameters.
    val valuesOfRequiredParameters: Map<KParameter, ImmutableList<TestParameterValue>> =
      parameters
        .withIndex()
        .filter { (_, parameter) -> !parameter.isOptional }
        .associate { (index, parameter) ->
          parameter to
            assertAtLeastOneValue(
              getExplicitValuesByIndex.apply(index).or { getImplicitValuesByIndex.apply(index) },
              functionDescription,
            )
        }

    var combinations: List<Map<KParameter, IndexedTestParameterValue>> = listOf(emptyMap())
    for (parameter in parameters) {
      combinations = combinations.flatMap { combination ->
        val values: List<TestParameterValue> =
          if (parameter.isOptional) {
            getValuesFromDefaultValue(
              testInstance,
              function,
              jvmParameterTypeByParam,
              valuesOfRequiredParameters,
              combination,
              functionDescription,
            )
          } else {
            valuesOfRequiredParameters.getValue(parameter)
          }
        values.mapIndexed { valueIndex, value ->
          combination + (parameter to IndexedTestParameterValue(value, valueIndex))
        }
      }
    }

    return ImmutableList.copyOf(
      combinations.map { combination ->
        ImmutableList.copyOf(parameters.map(combination::getValue))
      }
    )
  }

  override fun adaptParametersForJvmCall(
    executable: JavaCompatibilityExecutable,
    parameterValues: List<Any?>,
  ): List<Any?> {
    val adapter = unwrapCacheExceptions {
      jvmCallAdapterCache.get(executable.javaReflectVersion) { createJvmCallAdapter(executable) }
    }
    return adapter.adapt(parameterValues)
  }

  override fun adaptFieldValueForJvmSet(field: Field, value: Any?): Any? {
    val unboxer = unwrapCacheExceptions { fieldUnboxerCache.get(field) }.orNull() ?: return value
    return unboxer.maybeUnbox(value)
  }

  override fun getDisplayMethodName(method: Method, testClass: Class<*>): String {
    val unmangled = unmangleValueClassMethodName(method) ?: return method.name
    if (hasCollidingOverload(method, testClass, unmangled)) {
      return method.name
    }
    return unmangled.displayName
  }

  private inline fun <T> unwrapCacheExceptions(block: () -> T): T {
    return try {
      block()
    } catch (e: UncheckedExecutionException) {
      throw e.cause ?: e
    } catch (e: ExecutionError) {
      throw e.cause ?: e
    } catch (e: ExecutionException) {
      throw RuntimeException(e.cause ?: e)
    }
  }

  private fun createJvmCallAdapter(executable: JavaCompatibilityExecutable): JvmCallAdapter {
    val javaExecutable = executable.javaReflectVersion
    // Assumes callers do not pass Kotlin default-argument synthetic constructors (which also take
    // a preceding int bitmask parameter), as TestParameterInjectorInternalUtils.getOnlyConstructor
    // filters those out.
    val appendNullDefaultConstructorMarker =
      javaExecutable is Constructor<*> &&
        TestParameterInjectorSharedUtils.hasTrailingKotlinDefaultConstructorMarker(javaExecutable)

    val function =
      try {
        executableToFunction(executable)
      } catch (_: GetJavaExecutableFailureException) {
        // For some Android methods, kFunction.javaMethod fails because of a Kotlin-internal
        // consistency check. This is a workaround to avoid breaking these tests.
        return JvmCallAdapter(
          unboxers = emptyList(),
          appendNullDefaultConstructorMarker = appendNullDefaultConstructorMarker,
        )
      }

    val parameters = function.parameters.filter { it.kind == KParameter.Kind.VALUE }
    val jvmParameterTypes = executable.parameterTypes
    if (parameters.size != jvmParameterTypes.size) {
      return JvmCallAdapter(
        unboxers = emptyList(),
        appendNullDefaultConstructorMarker = appendNullDefaultConstructorMarker,
      )
    }

    val unboxers = parameters.mapIndexed { index, parameter ->
      createUnboxerIfNeeded(parameter.type, jvmParameterTypes[index])
    }
    return JvmCallAdapter(unboxers, appendNullDefaultConstructorMarker)
  }

  private fun createUnboxerIfNeeded(kotlinType: KType, jvmType: Class<*>): ValueClassUnboxer? {
    val kClass = kotlinType.classifier as? KClass<*> ?: return null
    if (jvmType == kClass.java || !kClass.isValue) {
      return null
    }
    val unboxMethod = kClass.java.getDeclaredMethod("unbox-impl").apply { isAccessible = true }
    return ValueClassUnboxer(kClass.java, unboxMethod)
  }

  private fun fieldToProperty(field: Field): KProperty<*>? {
    val properties =
      try {
        field.declaringClass.kotlin.declaredMemberProperties
      } catch (e: LinkageError) {
        // Rethrow NoClassDefFoundError and similar linkage errors. We don't want to swallow these.
        throw e
      } catch (_: Error) {
        // For some Android classes, kotlin reflection fails because of a Kotlin-internal
        // consistency check. This is a workaround to avoid breaking these tests.
        return null
      }
    for (property in properties) {
      val javaField =
        try {
          property.javaField
        } catch (e: LinkageError) {
          throw e
        } catch (_: Error) {
          continue
        }
      if (javaField == field) {
        return property
      }
    }
    return null
  }

  private fun maybeBoxForKotlinCall(
    parameter: KParameter,
    jvmParameterType: Class<*>,
    value: Any?,
  ): Any? {
    val kClass = parameter.type.classifier as? KClass<*> ?: return value
    if (!kClass.isValue || jvmParameterType == kClass.java || kClass.java.isInstance(value)) {
      return value
    }
    if (value == null && parameter.type.isMarkedNullable) {
      return null
    }
    val boxMethod =
      kClass.java.declaredMethods
        .single { it.name == "box-impl" && it.parameterTypes.size == 1 }
        .apply { isAccessible = true }
    return boxMethod.invoke(null, value)
  }

  private fun executableToFunction(executable: JavaCompatibilityExecutable): KFunction<*> {
    val kClass = executable.declaringClass.kotlin

    val candidates: Collection<*> =
      when (executable.javaReflectVersion) {
        is Method -> kClass.members
        is Constructor<*> -> kClass.constructors
        else -> throw IllegalArgumentException("Unsupported executable type: $executable")
      }
    val matches = mutableListOf<KFunction<*>>()
    var caughtError = false
    for (candidate in candidates) {
      if (candidate is KFunction<*>) {
        val candidateJavaExecutable: Any?
        try {
          // Using if statements instead of when because Kotlin's compiler can optimize the Method
          // and Constructor types into an Executable, which fails on older Android SDKs.
          if (executable.javaReflectVersion is Method) {
            candidateJavaExecutable = candidate.javaMethod
          } else if (executable.javaReflectVersion is Constructor<*>) {
            candidateJavaExecutable = candidate.javaConstructor
          } else {
            throw IllegalArgumentException("Unsupported executable type: $executable")
          }
        } catch (e: LinkageError) {
          // Rethrow NoClassDefFoundError and similar linkage errors. We don't want to
          // swallow these.
          throw e
        } catch (_: Error) {
          // For some Android methods, kFunction.javaMethod fails because of a Kotlin-internal
          // consistency check. If this happens, only throw a GetJavaExecutableFailureException if
          // the method we are looking for has this error.
          caughtError = true
          continue
        }
        if (candidateJavaExecutable == executable.javaReflectVersion) {
          matches.add(candidate)
        }
      }
    }
    if (matches.isEmpty() && caughtError) {
      throw GetJavaExecutableFailureException()
    } else {
      return matches.single()
    }
  }

  /**
   * Returns the values produced by the default value expression of the first parameter that is
   * missing from [resolvedValues].
   *
   * @param valuesOfRequiredParameters the values of all parameters without a default value.
   *   [KFunction.callBy] requires a value for each of those, including the ones that come after the
   *   default value being evaluated. Those later values can never be referenced by the default
   *   value expression (Kotlin only allows references to preceding parameters), so an arbitrary
   *   value is passed for them.
   * @param resolvedValues the values of all parameters that precede the one being evaluated.
   */
  private fun getValuesFromDefaultValue(
    testInstance: Any?,
    function: KFunction<*>,
    jvmParameterTypeByParam: Map<KParameter, Class<*>>,
    valuesOfRequiredParameters: Map<KParameter, ImmutableList<TestParameterValue>>,
    resolvedValues: Map<KParameter, IndexedTestParameterValue>,
    functionDescription: String,
  ): ImmutableList<TestParameterValue> {
    try {
      // Only relevant for JUnit5 @Nested classes: callBy() fails for inner class constructors.
      val unused =
        function.callByWithInnerClassWorkaround(
          if (testInstance == null) {
            mapOf()
          } else {
            mapOf(
              function.parameters.single { it.kind == KParameter.Kind.INSTANCE } to testInstance
            )
          } +
            valuesOfRequiredParameters.mapValues { (param, values) ->
              maybeBoxForKotlinCall(
                param,
                jvmParameterTypeByParam.getValue(param),
                values[0].wrappedValue,
              )
            } +
            resolvedValues.mapValues { (param, value) ->
              maybeBoxForKotlinCall(
                param,
                jvmParameterTypeByParam.getValue(param),
                value.value.wrappedValue,
              )
            }
        )
      throw RuntimeException(
        "$functionDescription: Expected all default parameter values to" +
          " be produced by a call to KotlinTestParameters.testValues()"
      )
    } catch (e: InvocationTargetException) {
      val cause = e.cause
      when (cause) {
        is KotlinTestParameters.KotlinDefaultParameterHolderException ->
          return assertAtLeastOneValue(
            ImmutableList.copyOf(cause.testParameterValues),
            functionDescription,
          )
        else ->
          throw IllegalStateException(
            "$functionDescription: Caught exception while getting the default" +
              " parameter values",
            e,
          )
      }
    }
  }

  /**
   * Does the same as [KFunction.callBy], with a workaround for inner class constructors. This is
   * only relevant for JUnit5 `@Nested` classes.
   *
   * `callBy()` fails for an inner class constructor that has to evaluate a default parameter value
   * (with an error like "Callable expects 5 arguments, but 4 were provided"), because
   * kotlin-reflect counts the enclosing instance twice. This workaround directly calls the
   * synthetic constructor that the Kotlin compiler generates for default parameter values instead.
   * Its parameters are the enclosing instance, the declared parameters, a bit mask of the declared
   * parameters that should get their default value, and a marker that is always null.
   *
   * To keep this workaround simple, more than 32 parameters are not supported, because they would
   * need more than one bit mask.
   */
  private fun KFunction<*>.callByWithInnerClassWorkaround(arguments: Map<KParameter, Any?>): Any? {
    val constructor = javaConstructor
    if (constructor == null || parameters.none { it.kind == KParameter.Kind.INSTANCE }) {
      isAccessible = true
      return callBy(arguments)
    }

    val instanceParameter = parameters.single { it.kind == KParameter.Kind.INSTANCE }
    require(arguments[instanceParameter] != null) {
      "Missing enclosing instance argument for ${constructor.declaringClass.simpleName}"
    }
    require(parameters.size <= 33) {
      "Inner class constructors with more than 32 parameters are not supported for Kotlin default" +
        " parameter values, found ${parameters.size - 1} in ${constructor.declaringClass.simpleName}"
    }
    val syntheticConstructor =
      constructor.declaringClass.declaredConstructors.single {
        TestParameterInjectorSharedUtils.hasTrailingKotlinDefaultConstructorMarker(it) &&
          it.parameterTypes.size == parameters.size + 2 // The bit mask and the marker
      }
    var defaultValuesMask = 0
    val jvmArguments = parameters.mapIndexed { index, parameter ->
      if (parameter in arguments) {
        val value = arguments[parameter]
        val unboxer =
          createUnboxerIfNeeded(parameter.type, syntheticConstructor.parameterTypes[index])
        if (unboxer != null) unboxer.maybeUnbox(value) else value
      } else {
        // The enclosing instance (at index 0) is not part of the bit mask
        defaultValuesMask = defaultValuesMask or (1 shl (index - 1))
        Defaults.defaultValue(syntheticConstructor.parameterTypes[index])
      }
    }
    syntheticConstructor.isAccessible = true
    return syntheticConstructor.newInstance(*jvmArguments.toTypedArray(), defaultValuesMask, null)
  }

  private fun assertAtLeastOneValue(
    values: ImmutableList<TestParameterValue>,
    functionDescription: String,
  ): ImmutableList<TestParameterValue> {
    require(values.isNotEmpty()) {
      "$functionDescription: A default parameter value returned an empty" +
        " value list. This is not allowed, because it would cause the test to be skipped."
    }
    return values
  }

  private class ClassConstructors(
    val publicConstructors: ImmutableList<Constructor<*>>,
    val allConstructors: ImmutableList<Constructor<*>>,
  )

  /**
   * Unboxes Kotlin `@JvmInline value class` instances (not Java primitive wrappers) into their
   * underlying JVM representation via the compiler-generated `unbox-impl()` method.
   *
   * For example, `KotlinTestParameters.testValues(1.seconds)` yields a boxed
   * `kotlin.time.Duration`, whereas a Kotlin test method taking a non-null `Duration` compiles to a
   * JVM method taking `long`. Calling `unbox-impl()` extracts that `long` before reflective
   * invocation.
   */
  private class ValueClassUnboxer(
    private val valueClass: Class<*>,
    private val unboxMethod: Method,
  ) {
    fun maybeUnbox(value: Any?): Any? {
      return if (valueClass.isInstance(value)) unboxMethod.invoke(value) else value
    }
  }

  private class JvmCallAdapter(
    private val unboxers: List<ValueClassUnboxer?>,
    private val appendNullDefaultConstructorMarker: Boolean,
  ) {
    fun adapt(parameterValues: List<Any?>): List<Any?> {
      val result =
        ArrayList<Any?>(parameterValues.size + if (appendNullDefaultConstructorMarker) 1 else 0)
      for (i in parameterValues.indices) {
        val value = parameterValues[i]
        val unboxer = if (i < unboxers.size) unboxers[i] else null
        result.add(if (unboxer != null) unboxer.maybeUnbox(value) else value)
      }
      if (appendNullDefaultConstructorMarker) {
        result.add(null)
      }
      return result
    }
  }

  /**
   * Attempts to strip kotlinc's `-<7-char-hash>` value-class mangling suffix from [method], or
   * returns null if [method] does not have a recognizable value-class mangling suffix.
   *
   * Intentional simplifications (falling back conservatively to keeping the JVM method name):
   * - Only checks value-class parameters (excluding `kotlin.Result`), not return types or generic
   *   upper bounds, since JUnit test methods return `Unit` and are not generic.
   * - Does not reverse `-Xsanitize-parentheses` (`(` / `)` -> `$_`), so backtick names containing
   *   parentheses compiled with that flag keep their JVM name.
   * - Because `@JvmName` has `BINARY` retention, an explicit `@JvmName` matching `<kotlinName>-<7
   *   base64url chars>` (optionally followed by `$<module>` for `internal` functions) cannot be
   *   distinguished from a kotlinc mangling hash and will be stripped.
   */
  private fun unmangleValueClassMethodName(method: Method): UnmangledMethodName? {
    return try {
      val function = executableToFunction(JavaCompatibilityExecutable.create(method))
      val hasValueClassParam =
        function.parameters.any { param ->
          param.kind == KParameter.Kind.VALUE &&
            (param.type.classifier as? KClass<*>)?.isValue == true &&
            param.type.classifier != Result::class
        }
      if (!hasValueClassParam) {
        return null
      }

      val jvmName = method.name
      val kotlinName = function.name
      if (!jvmName.startsWith("$kotlinName-")) {
        return null
      }
      val match =
        VALUE_CLASS_MANGLING_SUFFIX_REGEX.matchEntire(jvmName.removePrefix(kotlinName))
          ?: return null
      val moduleSuffix = match.groupValues[1]
      if (moduleSuffix.isNotEmpty() && function.visibility != KVisibility.INTERNAL) {
        return null
      }
      UnmangledMethodName(kotlinName = kotlinName, displayName = kotlinName + moduleSuffix)
    } catch (e: LinkageError) {
      // Rethrow NoClassDefFoundError and similar linkage errors. We don't want to swallow these.
      throw e
    } catch (_: Error) {
      // For some Android classes, kotlin reflection fails because of a Kotlin-internal
      // consistency check. This is a workaround to avoid breaking these tests.
      null
    } catch (_: GetJavaExecutableFailureException) {
      null
    } catch (_: NoSuchElementException) {
      null
    }
  }

  /**
   * Checks whether unmangling [method] to [unmangled] would collide with another test method on
   * [testClass].
   *
   * Intentional simplifications:
   * - Inspects `testClass.methods` (all `public` JVM methods, which covers `public` and `internal`
   *   Kotlin methods as well as inherited/interface methods with overrides already deduplicated by
   *   the JVM) plus non-public, non-private methods in `testClass.declaredMethods` (covering
   *   `protected` Kotlin and package-private Java overloads declared on `testClass`, e.g. in JUnit
   *   5). Inherited non-public overloads declared on superclasses are not checked.
   * - Treats any annotated method (`annotations.isNotEmpty()`) as a potential test method rather
   *   than maintaining a list of JUnit4/JUnit5/custom test annotations; an annotated non-private
   *   non-test helper with the exact same name conservatively prevents unmangling.
   */
  private fun hasCollidingOverload(
    method: Method,
    testClass: Class<*>,
    unmangled: UnmangledMethodName,
  ): Boolean {
    return testClass.methods.any { collidesWith(it, method, unmangled) } ||
      testClass.declaredMethods.any {
        !Modifier.isPublic(it.modifiers) &&
          !Modifier.isPrivate(it.modifiers) &&
          collidesWith(it, method, unmangled)
      }
  }

  private fun collidesWith(other: Method, method: Method, unmangled: UnmangledMethodName): Boolean {
    if (
      other == method ||
        other.isSynthetic ||
        other.isBridge ||
        Modifier.isStatic(other.modifiers) ||
        other.annotations.isEmpty()
    ) {
      return false
    }
    if (other.name == unmangled.displayName) {
      return true
    }
    return other.parameterTypes.isNotEmpty() &&
      other.name.startsWith("${unmangled.kotlinName}-") &&
      isKotlinClass(other.declaringClass) &&
      unmangleValueClassMethodName(other)?.displayName == unmangled.displayName
  }

  private fun isKotlinClass(clazz: Class<*>): Boolean {
    return clazz.declaredAnnotations.any { it.annotationClass.java.name == "kotlin.Metadata" }
  }

  private class UnmangledMethodName(val kotlinName: String, val displayName: String)

  private val VALUE_CLASS_MANGLING_SUFFIX_REGEX = Regex("^-[A-Za-z0-9_-]{7}(\\$.+)?$")

  private class GetJavaExecutableFailureException : RuntimeException()
}
