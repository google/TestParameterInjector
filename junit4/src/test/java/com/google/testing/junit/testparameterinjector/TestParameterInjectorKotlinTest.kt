/*
 * Copyright 2022 Google Inc.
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

package com.google.testing.junit.testparameterinjector

import com.google.common.collect.ImmutableList
import com.google.common.collect.ImmutableMap
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.TruthJUnit.assume
import com.google.testing.junit.testparameterinjector.SharedTestUtilitiesJUnit4.SuccessfulTestCaseBase
import com.google.testing.junit.testparameterinjector.TestParameters.TestParametersValues
import java.lang.reflect.Modifier
import java.util.Arrays
import kotlin.annotation.AnnotationRetention.RUNTIME
import kotlin.annotation.AnnotationTarget.CLASS
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.junit.AfterClass
import org.junit.Assert.assertThrows
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters

@RunWith(Parameterized::class)
class TestParameterInjectorKotlinTest {

  // ********** Test cases ********** //
  // These test classes are all expected to run successfully

  @RunAsTest
  internal class TestParameter_MethodParam : SuccessfulTestCaseBase() {
    @Test
    fun testString(@TestParameter("a", "b") param: String) {
      storeTestParametersForThisTest(param)
    }

    @Test
    fun testEnum_selection(@TestParameter("RED", "GREEN") param: Color) {
      storeTestParametersForThisTest(param)
    }

    @Test
    fun testEnum_all(@TestParameter param: Color) {
      storeTestParametersForThisTest(param)
    }

    @Test
    fun testMultiple(
      @TestParameter("1", "8") width: Int,
      @TestParameter("1", "5.5") height: Double,
    ) {
      storeTestParametersForThisTest(width, height)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testString[a]", "a")
        .put("testString[b]", "b")
        .put("testEnum_selection[RED]", "RED")
        .put("testEnum_selection[GREEN]", "GREEN")
        .put("testEnum_all[RED]", "RED")
        .put("testEnum_all[BLUE]", "BLUE")
        .put("testEnum_all[GREEN]", "GREEN")
        .put("testMultiple[width=1,height=1.0]", "1:1.0")
        .put("testMultiple[width=1,height=5.5]", "1:5.5")
        .put("testMultiple[width=8,height=1.0]", "8:1.0")
        .put("testMultiple[width=8,height=5.5]", "8:5.5")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithValueClasses : SuccessfulTestCaseBase() {
    @Test
    fun testString(@TestParameter("a", "b") param: StringValueClass) {
      storeTestParametersForThisTest(param.onlyValue)
    }

    @Test
    fun testEnum_selection(@TestParameter("RED", "GREEN") param: ColorValueClass) {
      storeTestParametersForThisTest(param.onlyValue)
    }

    @Test
    fun testEnum_all(@TestParameter param: ColorValueClass) {
      storeTestParametersForThisTest(param.onlyValue)
    }

    @Test
    fun testMixed(
      @TestParameter("1", "8") width: Int,
      @TestParameter("1", "5.5") height: DoubleValueClass,
    ) {
      storeTestParametersForThisTest(width, height.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testString[a]", "a")
        .put("testString[b]", "b")
        .put("testEnum_selection[RED]", "RED")
        .put("testEnum_selection[GREEN]", "GREEN")
        .put("testEnum_all[RED]", "RED")
        .put("testEnum_all[BLUE]", "BLUE")
        .put("testEnum_all[GREEN]", "GREEN")
        .put("testMixed[width=1,height=1.0]", "1:1.0")
        .put("testMixed[width=1,height=5.5]", "1:5.5")
        .put("testMixed[width=8,height=1.0]", "8:1.0")
        .put("testMixed[width=8,height=5.5]", "8:5.5")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithHyphensAndJvmName : SuccessfulTestCaseBase() {
    @Test
    fun `return-NYC-9TH-feature`(@TestParameter("a") param: String) {
      storeTestParametersForThisTest(param)
    }

    @Test
    fun `test-1234567`(@TestParameter("a") param: String) {
      storeTestParametersForThisTest(param)
    }

    @Test
    fun `duration-NYC-9TH-feature`(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    @Test
    @JvmName("customName")
    fun testWithJvmName(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    @Test
    @JvmName("custom-name")
    fun testWithHyphenJvmName(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    @Test
    fun testWithSameNamedHelper(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest(testWithSameNamedHelper(duration.toString()))
    }

    private fun testWithSameNamedHelper(label: String): String = label

    @Suppress("unused") fun testWithSameNamedHelper(count: Int): Int = count

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("return-NYC-9TH-feature[a]", "a")
        .put("test-1234567[a]", "a")
        .put("duration-NYC-9TH-feature[1s]", "1s")
        .put("customName[1s]", "1s")
        .put("custom-name[1s]", "1s")
        .put("testWithSameNamedHelper[1s]", "1s")
        .buildOrThrow()
    }
  }

  internal open class ProtectedOverloadMethodHolder {
    @Test
    protected fun testProtectedUnique(@Suppress("UNUSED_PARAMETER") param: StringValueClass) {}

    @Test
    protected fun testProtectedOverloaded(@Suppress("UNUSED_PARAMETER") param: StringValueClass) {}

    @Test
    protected fun testProtectedOverloaded(@Suppress("UNUSED_PARAMETER") param: IntValueClass) {}

    @Test fun testPublicAndProtected(@Suppress("UNUSED_PARAMETER") param: StringValueClass) {}

    @Test protected fun testPublicAndProtected(@Suppress("UNUSED_PARAMETER") param: String) {}

    @Test
    fun testWithPrivateAnnotatedHelper(@Suppress("UNUSED_PARAMETER") param: StringValueClass) {}

    @Test
    @Suppress("unused", "UNUSED_PARAMETER")
    private fun testWithPrivateAnnotatedHelper(param: String) {}
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithOverloadedValueClasses : SuccessfulTestCaseBase() {
    @Test
    fun testOverloadedValueClasses(@TestParameter("a") param: StringValueClass) {
      storeTestParametersForThisTest("string:${param.onlyValue}")
    }

    @Test
    fun testOverloadedValueClasses(
      @TestParameter param: IntValueClass = KotlinTestParameters.testValues(IntValueClass(1))
    ) {
      storeTestParametersForThisTest("int:${param.onlyValue}")
    }

    @Test
    fun testOverloadedMixed(@TestParameter("a") param: StringValueClass) {
      storeTestParametersForThisTest("valueClass:${param.onlyValue}")
    }

    @Test
    fun testOverloadedMixed(@TestParameter("a") param: String) {
      storeTestParametersForThisTest("plain:$param")
    }

    @Test
    fun testUniqueValueClass(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    @Test
    fun testProtectedOverloadDisplayNames() {
      val holderClass = ProtectedOverloadMethodHolder::class.java
      val displayNames =
        holderClass.declaredMethods
          .filter { !it.isSynthetic && !it.isBridge && !Modifier.isPrivate(it.modifiers) }
          .map { method ->
            TestInfo.createWithoutParameters(method, holderClass, ImmutableList.of()).name
          }
      assertThat(displayNames)
        .containsExactly(
          "testProtectedUnique",
          "testProtectedOverloaded-HMW45e8",
          "testProtectedOverloaded-5GmyPWE",
          "testPublicAndProtected-HMW45e8",
          "testPublicAndProtected",
          "testWithPrivateAnnotatedHelper",
        )
      storeTestParametersForThisTest()
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testOverloadedValueClasses-HMW45e8[a]", "string:a")
        .put("testOverloadedValueClasses-5GmyPWE[IntValueClass(onlyValue=1)]", "int:1")
        .put("testOverloadedMixed-HMW45e8[a]", "valueClass:a")
        .put("testOverloadedMixed[a]", "plain:a")
        .put("testUniqueValueClass[1s]", "1s")
        .put("testProtectedOverloadDisplayNames", "")
        .buildOrThrow()
    }
  }

  internal abstract class BaseWithValueClassTestMethods : SuccessfulTestCaseBase() {
    @Test
    fun testInherited(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    @Test
    open fun testOverridden(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      storeTestParametersForThisTest("base:$duration")
    }

    @Test
    fun testInheritedOverload(@TestParameter("a") param: StringValueClass) {
      storeTestParametersForThisTest("base:${param.onlyValue}")
    }
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithInheritedValueClasses :
    BaseWithValueClassTestMethods() {
    @Test
    override fun testOverridden(@TestParameter duration: Duration) {
      storeTestParametersForThisTest("sub:$duration")
    }

    @Test
    fun testInheritedOverload(@TestParameter("a") param: String) {
      storeTestParametersForThisTest("sub:$param")
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testInherited[1s]", "1s")
        .put("testOverridden[1s]", "sub:1s")
        .put("testInheritedOverload-HMW45e8[a]", "base:a")
        .put("testInheritedOverload[a]", "sub:a")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithInternalValueClass {
    @get:Rule val testName = TestName()

    @Test
    internal fun testInternalDuration(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds, 2.seconds)
    ) {
      assertThat(testName.methodName).startsWith("testInternalDuration\$")
      assertThat(testName.methodName).doesNotContain("-LRDsOJo")
      assertThat(testName.methodName).endsWith("[$duration]")
      recordedCases.add("unique:$duration")
    }

    @Test
    internal fun testInternalOverload(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds)
    ) {
      assertThat(testName.methodName).startsWith("testInternalOverload-LRDsOJo\$")
      assertThat(testName.methodName).endsWith("[$duration]")
      recordedCases.add("overload:$duration")
    }

    @Test
    internal fun testInternalOverload(
      @TestParameter label: String = KotlinTestParameters.testValues("a")
    ) {
      assertThat(testName.methodName).startsWith("testInternalOverload\$")
      assertThat(testName.methodName).endsWith("[$label]")
      recordedCases.add("overload:$label")
    }

    companion object {
      private val recordedCases = mutableListOf<String>()

      @BeforeClass
      @JvmStatic
      fun reset() {
        recordedCases.clear()
      }

      @AfterClass
      @JvmStatic
      fun verifyAllRan() {
        assertThat(recordedCases)
          .containsExactly("unique:1s", "unique:2s", "overload:1s", "overload:a")
      }
    }
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithValueClass_MaxLengthBoundary :
    SuccessfulTestCaseBase() {
    @Test
    fun test(
      @TestParameter
      duration: Duration =
        KotlinTestParameters.namedTestValues(
          // "test[" (5) + 194 chars + "]" (1) == 200 (MAX_TEST_NAME_LENGTH); would exceed 200 if
          // the -LRDsOJo suffix were still included.
          LONG_PARAM_NAME to 1.seconds
        )
    ) {
      storeTestParametersForThisTest(duration)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[$LONG_PARAM_NAME]", "1s")
        .buildOrThrow()
    }

    companion object {
      private val LONG_PARAM_NAME = "a".repeat(194)
    }
  }

  @RunAsTest
  internal class TestParameter_Field : SuccessfulTestCaseBase() {
    @TestParameter("1", "2") var width: Int? = null

    @Test
    fun test() {
      storeTestParametersForThisTest(width)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[width=1]", "1")
        .put("test[width=2]", "2")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithValueClass : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = DoubleValueClassProvider::class)
    var width: DoubleValueClass? = null

    @Test
    fun test() {
      storeTestParametersForThisTest(width?.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[DoubleValueClass(onlyValue=1.0)]", "1.0")
        .put("test[DoubleValueClass(onlyValue=2.5)]", "2.5")
        .buildOrThrow()
    }

    private class DoubleValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<DoubleValueClass> {
        return ImmutableList.of(DoubleValueClass(1.0), DoubleValueClass(2.5))
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithDuration : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = DurationProvider::class)
    private var duration: Duration = Duration.ZERO

    @Test
    fun test() {
      storeTestParametersForThisTest(duration)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[1s]", "1s")
        .put("test[2s]", "2s")
        .buildOrThrow()
    }

    private class DurationProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<Duration> {
        return listOf(1.seconds, 2.seconds)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithNullableStringValueClass : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = NullableStringValueClassProvider::class)
    var text: StringValueClass? = null

    @Test
    fun test() {
      storeTestParametersForThisTest(text?.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[StringValueClass(onlyValue=a)]", "a")
        .put("test[text=null]", "null")
        .buildOrThrow()
    }

    private class NullableStringValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<StringValueClass?> {
        return listOf(StringValueClass("a"), null)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithValueClassWrappingNullable : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = NullableStringValueClassProvider::class)
    var text: NullableStringValueClass = NullableStringValueClass(null)

    @Test
    fun test() {
      storeTestParametersForThisTest(text.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[NullableStringValueClass(onlyValue=a)]", "a")
        .put("test[NullableStringValueClass(onlyValue=null)]", "null")
        .buildOrThrow()
    }

    private class NullableStringValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<NullableStringValueClass> {
        return listOf(NullableStringValueClass("a"), NullableStringValueClass(null))
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithNullableValueClassWrappingNullable :
    SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = NullableStringValueClassProvider::class)
    var text: NullableStringValueClass? = null

    @Test
    fun test() {
      storeTestParametersForThisTest(
        if (text == null) "null-wrapper" else "wrapped(${text!!.onlyValue})"
      )
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[NullableStringValueClass(onlyValue=a)]", "wrapped(a)")
        .put("test[NullableStringValueClass(onlyValue=null)]", "wrapped(null)")
        .put("test[text=null]", "null-wrapper")
        .buildOrThrow()
    }

    private class NullableStringValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<NullableStringValueClass?> {
        return listOf(NullableStringValueClass("a"), NullableStringValueClass(null), null)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithStringParsedValueClass : SuccessfulTestCaseBase() {
    @TestParameter("a", "b") private var text: StringValueClass = StringValueClass("")

    @Test
    fun test() {
      storeTestParametersForThisTest(text.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[a]", "a")
        .put("test[b]", "b")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithNestedValueClass : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = NestedIntValueClassProvider::class)
    var nested: NestedIntValueClass = NestedIntValueClass(IntValueClass(0))

    @Test
    fun test() {
      storeTestParametersForThisTest(nested.inner.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[NestedIntValueClass(inner=IntValueClass(onlyValue=1))]", "1")
        .put("test[NestedIntValueClass(inner=IntValueClass(onlyValue=2))]", "2")
        .buildOrThrow()
    }

    private class NestedIntValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<NestedIntValueClass> {
        return listOf(NestedIntValueClass(IntValueClass(1)), NestedIntValueClass(IntValueClass(2)))
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithResult : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = ResultProvider::class)
    var result: Result<String> = Result.success("")

    @Test
    fun test() {
      storeTestParametersForThisTest(result.getOrNull() ?: result.exceptionOrNull()?.message)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[ok]", "hello")
        .put("test[err]", "boom")
        .buildOrThrow()
    }

    private class ResultProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<TestParameterValue> {
        return listOf(
          value(Result.success("hello")).withName("ok"),
          value(Result.failure<String>(IllegalStateException("boom"))).withName("err"),
        )
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithValueClassAsInterface : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = InterfaceValueClassProvider::class)
    var asInterface: TestInterface = InterfaceImpl("")

    @Test
    fun test() {
      storeTestParametersForThisTest(asInterface::class.simpleName, asInterface.describe())
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put(
          "test[InterfaceValueClass(inner=InterfaceImpl(y))]",
          "InterfaceValueClass:wrapped(impl(y))",
        )
        .buildOrThrow()
    }

    private class InterfaceValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<TestInterface> {
        return listOf(InterfaceValueClass(InterfaceImpl("y")))
      }
    }
  }

  internal abstract class BaseWithValueClassField : SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = DurationProvider::class)
    private var baseDuration: Duration = Duration.ZERO

    protected fun baseDuration(): Duration = baseDuration

    private class DurationProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<Duration> {
        return listOf(1.seconds, 2.seconds)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithInheritedValueClass : BaseWithValueClassField() {
    @Test
    fun test() {
      storeTestParametersForThisTest(baseDuration())
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[1s]", "1s")
        .put("test[2s]", "2s")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_Field_WithMultipleProperties : SuccessfulTestCaseBase() {
    val computedProperty: String
      get() = "computed"

    @TestParameter(valuesProvider = DurationProvider::class)
    private var duration: Duration = Duration.ZERO

    private val label: String = "ignored"

    @Test
    fun test() {
      storeTestParametersForThisTest(computedProperty, duration, label)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[1s]", "computed:1s:ignored")
        .put("test[2s]", "computed:2s:ignored")
        .buildOrThrow()
    }

    private class DurationProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<Duration> {
        return listOf(1.seconds, 2.seconds)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_ConstructorParam : SuccessfulTestCaseBase {
    val width: Int

    constructor(@TestParameter("1", "2") width: Int) {
      this.width = width
    }

    @Test
    fun test() {
      storeTestParametersForThisTest(width)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[width=1]", "1")
        .put("test[width=2]", "2")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_PrimaryConstructorParam(
    @TestParameter private val testBoolean: Boolean
  ) : SuccessfulTestCaseBase() {

    @Test
    fun testWithPrimaryConstructorParam() {
      storeTestParametersForThisTest(testBoolean)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testWithPrimaryConstructorParam[testBoolean=false]", "false")
        .put("testWithPrimaryConstructorParam[testBoolean=true]", "true")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_OnMethod() : SuccessfulTestCaseBase() {

    @Test
    fun test(
      @TestParameter width: Int = KotlinTestParameters.testValues(5, 6),
      @TestParameter("11") height: Int,
      @TestParameter
      middle: PointDataClass = KotlinTestParameters.testValuesIn(listOf(PointDataClass(1.0, 2.0))),
      @TestParameter
      hasDepth: Boolean =
        KotlinTestParameters.namedTestValues("hasDepth" to true, "noDepth" to false),
      @TestParameter("false") isCircular: Boolean,
    ) {
      storeTestParametersForThisTest(width, height, middle, hasDepth, isCircular)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put(
          "test[width=5,height=11,PointDataClass(x=1.0, y=2.0),hasDepth,isCircular=false]",
          "5:11:PointDataClass(x=1.0, y=2.0):true:false",
        )
        .put(
          "test[width=5,height=11,PointDataClass(x=1.0, y=2.0),noDepth,isCircular=false]",
          "5:11:PointDataClass(x=1.0, y=2.0):false:false",
        )
        .put(
          "test[width=6,height=11,PointDataClass(x=1.0, y=2.0),hasDepth,isCircular=false]",
          "6:11:PointDataClass(x=1.0, y=2.0):true:false",
        )
        .put(
          "test[width=6,height=11,PointDataClass(x=1.0, y=2.0),noDepth,isCircular=false]",
          "6:11:PointDataClass(x=1.0, y=2.0):false:false",
        )
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_OnMethod_withParameterizedConstructor(
    @TestParameter("1", "2") private val width: Int
  ) : SuccessfulTestCaseBase() {

    @Test
    fun test(
      @TestParameter height: Int = KotlinTestParameters.testValues(11, 12),
      @TestParameter("false") isCircular: Boolean,
    ) {
      storeTestParametersForThisTest(width, height, isCircular)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[width=1,height=11,isCircular=false]", "1:11:false")
        .put("test[width=1,height=12,isCircular=false]", "1:12:false")
        .put("test[width=2,height=11,isCircular=false]", "2:11:false")
        .put("test[width=2,height=12,isCircular=false]", "2:12:false")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_DependingOnEarlierMethodParam :
    SuccessfulTestCaseBase() {

    @Test
    fun test(
      @TestParameter start: Int = KotlinTestParameters.testValues(1, 2),
      @TestParameter end: Int = KotlinTestParameters.testValuesIn(start..3),
    ) {
      storeTestParametersForThisTest(start, end)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[start=1,end=1]", "1:1")
        .put("test[start=1,end=2]", "1:2")
        .put("test[start=1,end=3]", "1:3")
        .put("test[start=2,end=2]", "2:2")
        .put("test[start=2,end=3]", "2:3")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_DependingOnMethodParamWithoutDefaultValue :
    SuccessfulTestCaseBase() {

    @Test
    fun test(
      @TestParameter("1", "2") start: Int,
      @TestParameter end: Int = KotlinTestParameters.testValuesIn(start..3),
      // This parameter has no default value, but it comes after one that has:
      @TestParameter("false") isCircular: Boolean,
    ) {
      storeTestParametersForThisTest(start, end, isCircular)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[start=1,end=1,isCircular=false]", "1:1:false")
        .put("test[start=1,end=2,isCircular=false]", "1:2:false")
        .put("test[start=1,end=3,isCircular=false]", "1:3:false")
        .put("test[start=2,end=2,isCircular=false]", "2:2:false")
        .put("test[start=2,end=3,isCircular=false]", "2:3:false")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_DependingOnField : SuccessfulTestCaseBase() {
    @TestParameter("1", "2") private var start: Int = 0

    @Test
    fun test(@TestParameter end: Int = KotlinTestParameters.testValuesIn(start..3)) {
      storeTestParametersForThisTest(start, end)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[start=1,end=1]", "1:1")
        .put("test[start=1,end=2]", "1:2")
        .put("test[start=1,end=3]", "1:3")
        .put("test[start=2,end=2]", "2:2")
        .put("test[start=2,end=3]", "2:3")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_DependingOnValueClassField :
    SuccessfulTestCaseBase() {
    @TestParameter(valuesProvider = DurationProvider::class)
    private var start: Duration = Duration.ZERO

    @Test
    fun test(
      @TestParameter end: Duration = KotlinTestParameters.testValues(start, start + 1.seconds)
    ) {
      storeTestParametersForThisTest(start, end)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[1s,1s]", "1s:1s")
        .put("test[1s,2s]", "1s:2s")
        .put("test[2s,2s]", "2s:2s")
        .put("test[2s,3s]", "2s:3s")
        .buildOrThrow()
    }

    private class DurationProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<Duration> {
        return listOf(1.seconds, 2.seconds)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_DependingOnConstructorParam(
    @TestParameter("1", "2") private val start: Int
  ) : SuccessfulTestCaseBase() {

    @Test
    fun test(@TestParameter end: Int = KotlinTestParameters.testValuesIn(start..3)) {
      storeTestParametersForThisTest(start, end)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[start=1,end=1]", "1:1")
        .put("test[start=1,end=2]", "1:2")
        .put("test[start=1,end=3]", "1:3")
        .put("test[start=2,end=2]", "2:2")
        .put("test[start=2,end=3]", "2:3")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_PrimaryConstructorParam_WithValueClass(
    @TestParameter("a", "b") private val param: StringValueClass
  ) : SuccessfulTestCaseBase() {

    @Test
    fun test() {
      storeTestParametersForThisTest(param.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[a]", "a")
        .put("test[b]", "b")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_PrimaryConstructorParam_WithValueClass_AndPrivateConstructor(
    @TestParameter("a", "b") private val param: StringValueClass
  ) : SuccessfulTestCaseBase() {
    @Suppress("unused") private constructor() : this(StringValueClass("unused"))

    @Test
    fun test() {
      storeTestParametersForThisTest(param.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[a]", "a")
        .put("test[b]", "b")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_MethodParam_WithDuration_ValuesProvider : SuccessfulTestCaseBase() {
    @Test
    fun testDuration(@TestParameter(valuesProvider = DurationProvider::class) duration: Duration) {
      storeTestParametersForThisTest(duration)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testDuration[1s]", "1s")
        .put("testDuration[2s]", "2s")
        .buildOrThrow()
    }

    private class DurationProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<Duration> {
        return listOf(1.seconds, 2.seconds)
      }
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_OnMethod_WithKotlinStdlibValueClasses :
    SuccessfulTestCaseBase() {

    @Test
    fun testDuration(
      @TestParameter duration: Duration = KotlinTestParameters.testValues(1.seconds, 2.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    @Test
    fun testUInt(
      @TestParameter count: UInt = KotlinTestParameters.testValuesIn(listOf(0u, UInt.MAX_VALUE))
    ) {
      storeTestParametersForThisTest(count)
    }

    @Test
    fun testNamedDuration(
      @TestParameter
      duration: Duration =
        KotlinTestParameters.namedTestValues("short" to 1.seconds, "long" to 10.seconds)
    ) {
      storeTestParametersForThisTest(duration)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testDuration[1s]", "1s")
        .put("testDuration[2s]", "2s")
        .put("testUInt[0]", "0")
        .put("testUInt[4294967295]", "4294967295")
        .put("testNamedDuration[short]", "1s")
        .put("testNamedDuration[long]", "10s")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_OnMethod_WithCustomValueClasses :
    SuccessfulTestCaseBase() {

    @Test
    fun testReferenceBacked(
      @TestParameter
      param: StringValueClass =
        KotlinTestParameters.testValues(StringValueClass("a"), StringValueClass("b")),
      @TestParameter
      color: ColorValueClass = KotlinTestParameters.testValues(ColorValueClass(Color.RED)),
    ) {
      storeTestParametersForThisTest(param.onlyValue, color.onlyValue)
    }

    @Test
    fun testNamedDoubleValueClass(
      @TestParameter
      height: DoubleValueClass =
        KotlinTestParameters.namedTestValuesIn(
          mapOf("low" to DoubleValueClass(1.0), "high" to DoubleValueClass(5.5))
        )
    ) {
      storeTestParametersForThisTest(height.onlyValue)
    }

    @Test
    fun testNestedValueClass(
      @TestParameter
      nested: NestedIntValueClass =
        KotlinTestParameters.testValues(
          NestedIntValueClass(IntValueClass(1)),
          NestedIntValueClass(IntValueClass(2)),
        )
    ) {
      storeTestParametersForThisTest(nested.inner.onlyValue)
    }

    @Test
    fun testPrivatePropertyValueClass(
      @TestParameter
      secret: PrivatePropertyIntValueClass =
        KotlinTestParameters.testValues(
          PrivatePropertyIntValueClass(7),
          PrivatePropertyIntValueClass(8),
        )
    ) {
      storeTestParametersForThisTest(secret.expose())
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put(
          "testReferenceBacked[StringValueClass(onlyValue=a),ColorValueClass(onlyValue=RED)]",
          "a:RED",
        )
        .put(
          "testReferenceBacked[StringValueClass(onlyValue=b),ColorValueClass(onlyValue=RED)]",
          "b:RED",
        )
        .put("testNamedDoubleValueClass[low]", "1.0")
        .put("testNamedDoubleValueClass[high]", "5.5")
        .put("testNestedValueClass[NestedIntValueClass(inner=IntValueClass(onlyValue=1))]", "1")
        .put("testNestedValueClass[NestedIntValueClass(inner=IntValueClass(onlyValue=2))]", "2")
        .put("testPrivatePropertyValueClass[PrivatePropertyIntValueClass(onlyValue=7)]", "7")
        .put("testPrivatePropertyValueClass[PrivatePropertyIntValueClass(onlyValue=8)]", "8")
        .buildOrThrow()
    }
  }

  // Fails with kotlin-reflect before 2.3.20, which cannot call a function with its default values
  // if one of its parameters is a value class with a nullable underlying type:
  // https://youtrack.jetbrains.com/issue/KT-57357
  @RunAsTest(minKotlinVersion = "2.3.20")
  internal class TestParameter_WithDefaultValues_OnMethod_WithNullableValueClasses :
    SuccessfulTestCaseBase() {

    @Test
    fun testNullableValueClasses(
      @TestParameter duration: Duration? = KotlinTestParameters.testValues(1.seconds, null),
      @TestParameter
      text: StringValueClass? = KotlinTestParameters.testValues(StringValueClass("a"), null),
    ) {
      storeTestParametersForThisTest(duration, text?.onlyValue)
    }

    @Test
    fun testValueClassWrappingNullable(
      @TestParameter
      nonNullParam: NullableStringValueClass =
        KotlinTestParameters.testValues(
          NullableStringValueClass("a"),
          NullableStringValueClass(null),
        ),
      @TestParameter
      nullableParam: NullableStringValueClass? =
        KotlinTestParameters.testValues(
          NullableStringValueClass("b"),
          NullableStringValueClass(null),
          null,
        ),
    ) {
      storeTestParametersForThisTest(
        nonNullParam.onlyValue,
        if (nullableParam == null) "null-wrapper" else "wrapped(${nullableParam.onlyValue})",
      )
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testNullableValueClasses[1s,StringValueClass(onlyValue=a)]", "1s:a")
        .put("testNullableValueClasses[1s,text=null]", "1s:null")
        .put("testNullableValueClasses[duration=null,StringValueClass(onlyValue=a)]", "null:a")
        .put("testNullableValueClasses[duration=null,text=null]", "null:null")
        .put(
          "testValueClassWrappingNullable[NullableStringValueClass(onlyValue=a),NullableStringValueClass(onlyValue=b)]",
          "a:wrapped(b)",
        )
        .put(
          "testValueClassWrappingNullable[NullableStringValueClass(onlyValue=a),NullableStringValueClass(onlyValue=null)]",
          "a:wrapped(null)",
        )
        .put(
          "testValueClassWrappingNullable[NullableStringValueClass(onlyValue=a),nullableParam=null]",
          "a:null-wrapper",
        )
        .put(
          "testValueClassWrappingNullable[NullableStringValueClass(onlyValue=null),NullableStringValueClass(onlyValue=b)]",
          "null:wrapped(b)",
        )
        .put(
          "testValueClassWrappingNullable[NullableStringValueClass(onlyValue=null),NullableStringValueClass(onlyValue=null)]",
          "null:wrapped(null)",
        )
        .put(
          "testValueClassWrappingNullable[NullableStringValueClass(onlyValue=null),nullableParam=null]",
          "null:null-wrapper",
        )
        .buildOrThrow()
    }
  }

  // Fails with kotlin-reflect before 2.3.20 in the same way as the test class above.
  @RunAsTest(minKotlinVersion = "2.3.20")
  internal class TestParameter_WithDefaultValues_OnMethod_WithGenericValueClasses :
    SuccessfulTestCaseBase() {

    @Test
    fun testGenericValueClass(
      @TestParameter
      result: Result<String> =
        KotlinTestParameters.namedTestValues(
          "ok" to Result.success("hello"),
          "err" to Result.failure(IllegalStateException("boom")),
        ),
      @TestParameter
      box: GenericValueClass<Duration> =
        KotlinTestParameters.testValues(GenericValueClass(1.seconds)),
    ) {
      storeTestParametersForThisTest(
        result.getOrNull() ?: result.exceptionOrNull()?.message,
        box.value,
      )
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testGenericValueClass[ok,GenericValueClass(value=1s)]", "hello:1s")
        .put("testGenericValueClass[err,GenericValueClass(value=1s)]", "boom:1s")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_OnMethod_WithInterfaceValueClass :
    SuccessfulTestCaseBase() {

    @Test
    fun testValueClassImplementingInterface(
      @TestParameter
      wrapped: InterfaceValueClass =
        KotlinTestParameters.testValues(InterfaceValueClass(InterfaceImpl("x"))),
      @TestParameter
      asInterface: TestInterface =
        KotlinTestParameters.testValues(InterfaceValueClass(InterfaceImpl("y"))),
      @TestParameter asAny: Any = KotlinTestParameters.testValues(1.seconds, "str"),
    ) {
      storeTestParametersForThisTest(
        wrapped.inner::class.simpleName,
        wrapped.describe(),
        asInterface::class.simpleName,
        asInterface.describe(),
        asAny::class.simpleName,
        asAny,
      )
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put(
          "testValueClassImplementingInterface[InterfaceValueClass(inner=InterfaceImpl(x)),InterfaceValueClass(inner=InterfaceImpl(y)),1s]",
          "InterfaceImpl:wrapped(impl(x)):InterfaceValueClass:wrapped(impl(y)):Duration:1s",
        )
        .put(
          "testValueClassImplementingInterface[InterfaceValueClass(inner=InterfaceImpl(x)),InterfaceValueClass(inner=InterfaceImpl(y)),str]",
          "InterfaceImpl:wrapped(impl(x)):InterfaceValueClass:wrapped(impl(y)):String:str",
        )
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameter_WithDefaultValues_OnMethod_WithValueClasses_DependentAndMixed :
    SuccessfulTestCaseBase() {

    @Test
    fun testDependingOnEarlierValueClassParam(
      @TestParameter start: Duration = KotlinTestParameters.testValues(1.seconds, 2.seconds),
      @TestParameter end: Duration = KotlinTestParameters.testValues(start, start + 1.seconds),
    ) {
      storeTestParametersForThisTest(start, end)
    }

    @Test
    fun testDependingOnStringParsedValueClassParam(
      @TestParameter("a", "b") prefix: StringValueClass,
      @TestParameter
      suffix: String =
        KotlinTestParameters.testValues("${prefix.onlyValue}_1", "${prefix.onlyValue}_2"),
    ) {
      storeTestParametersForThisTest(prefix.onlyValue, suffix)
    }

    @Test
    fun testDependingOnNullableUnboxedValueClassParam(
      @TestParameter
      prefix: StringValueClass? = KotlinTestParameters.testValues(StringValueClass("a"), null),
      @TestParameter
      suffix: String =
        KotlinTestParameters.testValues(if (prefix == null) "was_null" else "${prefix.onlyValue}_1"),
    ) {
      storeTestParametersForThisTest(prefix?.onlyValue, suffix)
    }

    @Test
    fun testDependingOnStringParsedNullableWrapperValueClassParam(
      @TestParameter("null", "a") prefix: NullableStringValueClass,
      @TestParameter
      suffix: String =
        KotlinTestParameters.testValues(
          if (prefix.onlyValue == null) "wrapped_null" else "${prefix.onlyValue}_1"
        ),
    ) {
      storeTestParametersForThisTest(prefix.onlyValue, suffix)
    }

    @Test
    fun testDefaultBeforeImplicitValueClassParam(
      @TestParameter width: Int = KotlinTestParameters.testValues(1, 2),
      // This parameter has no default value, but it comes after one that has:
      @TestParameter enabled: BooleanValueClass,
    ) {
      storeTestParametersForThisTest(width, enabled.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("testDependingOnEarlierValueClassParam[1s,1s]", "1s:1s")
        .put("testDependingOnEarlierValueClassParam[1s,2s]", "1s:2s")
        .put("testDependingOnEarlierValueClassParam[2s,2s]", "2s:2s")
        .put("testDependingOnEarlierValueClassParam[2s,3s]", "2s:3s")
        .put("testDefaultBeforeImplicitValueClassParam[width=1,enabled=false]", "1:false")
        .put("testDefaultBeforeImplicitValueClassParam[width=1,enabled=true]", "1:true")
        .put("testDefaultBeforeImplicitValueClassParam[width=2,enabled=false]", "2:false")
        .put("testDefaultBeforeImplicitValueClassParam[width=2,enabled=true]", "2:true")
        .put("testDependingOnStringParsedValueClassParam[a,a_1]", "a:a_1")
        .put("testDependingOnStringParsedValueClassParam[a,a_2]", "a:a_2")
        .put("testDependingOnStringParsedValueClassParam[b,b_1]", "b:b_1")
        .put("testDependingOnStringParsedValueClassParam[b,b_2]", "b:b_2")
        .put(
          "testDependingOnNullableUnboxedValueClassParam[StringValueClass(onlyValue=a),a_1]",
          "a:a_1",
        )
        .put("testDependingOnNullableUnboxedValueClassParam[prefix=null,was_null]", "null:was_null")
        .put(
          "testDependingOnStringParsedNullableWrapperValueClassParam[prefix=null,wrapped_null]",
          "null:wrapped_null",
        )
        .put("testDependingOnStringParsedNullableWrapperValueClassParam[a,a_1]", "a:a_1")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameters_MethodParam : SuccessfulTestCaseBase() {
    @TestParameters("{width: 3, height: 8}")
    @TestParameters("{width: 5, height: 2.5}")
    @Test
    fun test(width: Int, height: Double) {
      storeTestParametersForThisTest(width, height)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[{width: 3, height: 8}]", "3:8.0")
        .put("test[{width: 5, height: 2.5}]", "5:2.5")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameters_MethodParam_WithValueClasses : SuccessfulTestCaseBase() {
    @TestParameters("{width: 3, height: 8}")
    @TestParameters("{width: 5, height: 2.5}")
    @Test
    fun test(width: Int, height: DoubleValueClass) {
      storeTestParametersForThisTest(width, height.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[{width: 3, height: 8}]", "3:8.0")
        .put("test[{width: 5, height: 2.5}]", "5:2.5")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameters_MethodParam_WithValueClasses_ValuesProvider :
    SuccessfulTestCaseBase() {
    @TestParameters(valuesProvider = ValueClassesProvider::class)
    @Test
    fun test(
      duration: Duration,
      text: StringValueClass,
      nullableText: NullableStringValueClass,
      result: Result<String>,
    ) {
      storeTestParametersForThisTest(
        duration,
        text.onlyValue,
        nullableText.onlyValue,
        result.getOrNull() ?: result.exceptionOrNull()?.message,
      )
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[ok]", "1s:a:c:hello")
        .put("test[err]", "2s:b:null:boom")
        .buildOrThrow()
    }

    private class ValueClassesProvider : TestParametersValuesProvider() {
      override fun provideValues(context: Context): List<TestParametersValues> {
        return listOf(
          TestParametersValues.builder()
            .name("ok")
            .addParameter("duration", 1.seconds)
            .addParameter("text", StringValueClass("a"))
            .addParameter("nullableText", NullableStringValueClass("c"))
            .addParameter("result", Result.success("hello"))
            .build(),
          TestParametersValues.builder()
            .name("err")
            .addParameter("duration", 2.seconds)
            .addParameter("text", StringValueClass("b"))
            .addParameter("nullableText", NullableStringValueClass(null))
            .addParameter("result", Result.failure<String>(IllegalStateException("boom")))
            .build(),
        )
      }
    }
  }

  @RunAsTest
  internal class TestParameters_ConstructorParam : SuccessfulTestCaseBase {
    val width: Int

    @TestParameters("{width: 1}")
    @TestParameters("{width: 2}")
    constructor(width: Int) {
      this.width = width
    }

    @Test
    fun test() {
      storeTestParametersForThisTest(width)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[{width: 1}]", "1")
        .put("test[{width: 2}]", "2")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameters_ConstructorParam_WithValueClass : SuccessfulTestCaseBase {
    val height: DoubleValueClass

    @TestParameters("{height: 8}")
    @TestParameters("{height: 2.5}")
    constructor(height: DoubleValueClass) {
      this.height = height
    }

    @Test
    fun test() {
      storeTestParametersForThisTest(height.onlyValue)
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[{height: 8}]", "8.0")
        .put("test[{height: 2.5}]", "2.5")
        .buildOrThrow()
    }
  }

  @RunAsTest
  internal class TestParameters_ConstructorParam_WithValueClasses_ValuesProvider
  @TestParameters(valuesProvider = ValueClassesProvider::class)
  constructor(
    private val duration: Duration,
    private val text: StringValueClass,
    private val result: Result<String>,
  ) : SuccessfulTestCaseBase() {

    @Test
    fun test() {
      storeTestParametersForThisTest(
        duration,
        text.onlyValue,
        result.getOrNull() ?: result.exceptionOrNull()?.message,
      )
    }

    override fun expectedTestNameToStringifiedParameters(): ImmutableMap<String, String> {
      return ImmutableMap.builder<String, String>()
        .put("test[ok]", "1s:a:hello")
        .put("test[err]", "2s:b:boom")
        .buildOrThrow()
    }

    private class ValueClassesProvider : TestParametersValuesProvider() {
      override fun provideValues(context: Context): List<TestParametersValues> {
        return listOf(
          TestParametersValues.builder()
            .name("ok")
            .addParameter("duration", 1.seconds)
            .addParameter("text", StringValueClass("a"))
            .addParameter("result", Result.success("hello"))
            .build(),
          TestParametersValues.builder()
            .name("err")
            .addParameter("duration", 2.seconds)
            .addParameter("text", StringValueClass("b"))
            .addParameter("result", Result.failure<String>(IllegalStateException("boom")))
            .build(),
        )
      }
    }
  }

  @RunAsTest(
    failsWithMessage =
      "TestParameter_WithDefaultValues_CombinedExplicitAndDefaultParameter.test():" +
        " @TestParameter annotation found on height with specified value and a default value, which" +
        " is not allowed"
  )
  internal class TestParameter_WithDefaultValues_CombinedExplicitAndDefaultParameter {
    @Test
    fun test(@TestParameter("11", "12") height: Int = KotlinTestParameters.testValues(11, 12)) {}
  }

  @RunAsTest(
    failsWithMessage =
      "TestParameter_WithDefaultValues_ParameterListIsEmpty.test(): A default parameter value" +
        " returned an empty value list. This is not allowed, because it would cause the test" +
        " to be skipped."
  )
  internal class TestParameter_WithDefaultValues_ParameterListIsEmpty {
    @Test fun test(@TestParameter height: Int = KotlinTestParameters.testValuesIn(listOf())) {}
  }

  @RunAsTest(
    failsWithMessage =
      "TestParameter_WithDefaultValues_NotViaTestValues.test():" +
        " Expected all default parameter values to be produced by a call to" +
        " KotlinTestParameters.testValues()"
  )
  internal class TestParameter_WithDefaultValues_NotViaTestValues {
    @Test fun test(@TestParameter height: Int = 12) {}
  }

  @RunAsTest(
    failsWithMessage =
      "Cannot map value 'DoubleValueClass(onlyValue=1.0)'" +
        " (class = class com.google.testing.junit.testparameterinjector." +
        "TestParameterInjectorKotlinTest\$DoubleValueClass) to parameter duration" +
        " (class = class java.lang.Long)"
  )
  internal class TestParameters_MethodParam_WithMismatchedValueClass_ValuesProvider {
    @TestParameters(valuesProvider = WrongValueClassProvider::class)
    @Test
    fun test(@Suppress("UNUSED_PARAMETER") duration: Duration) {}

    private class WrongValueClassProvider : TestParametersValuesProvider() {
      override fun provideValues(context: Context): List<TestParametersValues> {
        return listOf(
          TestParametersValues.builder()
            .name("wrong")
            .addParameter("duration", DoubleValueClass(1.0))
            .build()
        )
      }
    }
  }

  @RunAsTest(
    failsWithMessage =
      "Found 1 issues while initializing the test runner:\n\n" +
        "  - java.lang.IllegalStateException: ErrorProtectedConstructor_WithValueClass:" +
        " Expected exactly one constructor, but got []"
  )
  internal class ErrorProtectedConstructor_WithValueClass
  protected constructor(@TestParameter("a", "b") private val param: StringValueClass) {
    @Test fun test() {}
  }

  @RunAsTest(failsWithMessage = "java.lang.IllegalArgumentException")
  internal class TestParameter_Field_WithMismatchedValueClass {
    @TestParameter(valuesProvider = WrongValueClassProvider::class)
    var duration: Duration = Duration.ZERO

    @Test fun test() {}

    private class WrongValueClassProvider : TestParameterValuesProvider() {
      override fun provideValues(context: Context): List<Any> {
        return listOf(LongValueClass(1L))
      }
    }
  }

  @RunAsTest(
    failsWithMessage =
      "Found 1 issues while initializing the test runner:\n\n" +
        "  - java.lang.IllegalStateException: ErrorPrivateConstructor_WithDefaultValue:" +
        " Expected exactly one constructor, but got []"
  )
  internal class ErrorPrivateConstructor_WithDefaultValue
  private constructor(private val duration: Duration = 1.seconds) {
    @Test fun test() {}
  }

  // ********** Test infrastructure ********** //

  private val testClass: Class<*>

  constructor(@Suppress("UNUSED_PARAMETER") testName: String?, testClass: Class<*>) {
    this.testClass = testClass
  }

  @Test
  fun test_success() {
    assume().that(runAsTestAnnotation().failsWithMessage).isEmpty()
    assumeKotlinVersionIsSupported()

    SharedTestUtilitiesJUnit4.runTestsAndAssertNoFailures(
      object : PluggableTestRunner(testClass) {}
    )
  }

  @Test
  fun test_failure() {
    assume().that(runAsTestAnnotation().failsWithMessage).isNotEmpty()
    assumeKotlinVersionIsSupported()

    val throwable =
      assertThrows(Throwable::class.java) {
        SharedTestUtilitiesJUnit4.runTestsAndAssertNoFailures(
          object : PluggableTestRunner(testClass) {}
        )
      }

    assertThat(throwable).hasMessageThat().contains(runAsTestAnnotation().failsWithMessage)
  }

  private fun runAsTestAnnotation(): RunAsTest = testClass.getAnnotation(RunAsTest::class.java)!!

  private fun assumeKotlinVersionIsSupported() {
    val minKotlinVersion = runAsTestAnnotation().minKotlinVersion
    if (minKotlinVersion.isNotEmpty()) {
      val (major, minor, patch) = minKotlinVersion.split(".").map { it.toInt() }
      // This is the version of kotlin-stdlib. kotlin-reflect has the same version in all builds of
      // this test.
      assume()
        .withMessage("Needs Kotlin %s or newer", minKotlinVersion)
        .that(KotlinVersion.CURRENT.isAtLeast(major, minor, patch))
        .isTrue()
    }
  }

  companion object {
    @JvmStatic
    @Parameters(name = "{0}")
    fun parameters(): Collection<Array<Any>> {
      return Arrays.stream(TestParameterInjectorKotlinTest::class.java.classes)
        .filter { cls: Class<*> -> cls.isAnnotationPresent(RunAsTest::class.java) }
        .map { cls: Class<*> -> arrayOf<Any>(cls.simpleName, cls) }
        .collect(ImmutableList.toImmutableList())
    }
  }

  @Target(CLASS)
  @Retention(RUNTIME)
  annotation class RunAsTest(
    val failsWithMessage: String = "",
    /**
     * The oldest Kotlin version that the test class passes with (e.g. "2.3.20"). The test class is
     * skipped when running with an older version. Empty means that it passes with all versions.
     */
    val minKotlinVersion: String = "",
  )

  // ********** Test subtypes ********** //
  enum class Color {
    RED,
    BLUE,
    GREEN,
  }

  @JvmInline value class ColorValueClass(val onlyValue: Color)

  @JvmInline value class StringValueClass(val onlyValue: String)

  @JvmInline value class DoubleValueClass(val onlyValue: Double)

  @JvmInline value class BooleanValueClass(val onlyValue: Boolean)

  @JvmInline value class IntValueClass(val onlyValue: Int)

  @JvmInline value class LongValueClass(val onlyValue: Long)

  @JvmInline value class NestedIntValueClass(val inner: IntValueClass)

  @JvmInline value class NullableStringValueClass(val onlyValue: String?)

  @JvmInline value class GenericValueClass<T>(val value: T)

  @JvmInline
  internal value class PrivatePropertyIntValueClass(private val onlyValue: Int) {
    fun expose(): Int = onlyValue
  }

  interface TestInterface {
    fun describe(): String
  }

  class InterfaceImpl(private val label: String) : TestInterface {
    override fun describe(): String = "impl($label)"

    override fun toString(): String = "InterfaceImpl($label)"
  }

  @JvmInline
  value class InterfaceValueClass(val inner: TestInterface) : TestInterface {
    override fun describe(): String = "wrapped(${inner.describe()})"
  }

  data class PointDataClass(val x: Double, val y: Double)
}
