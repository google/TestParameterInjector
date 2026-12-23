/*
 * Copyright 2021 Google Inc.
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

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;

import com.google.auto.value.AutoValue;
import com.google.auto.value.extension.memoized.Memoized;
import com.google.common.base.Joiner;
import com.google.common.base.Strings;
import com.google.common.collect.ContiguousSet;
import com.google.common.collect.DiscreteDomain;
import com.google.common.collect.FluentIterable;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Multimap;
import com.google.common.collect.MultimapBuilder;
import com.google.common.collect.Range;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/** A POJO containing information about a test (name and anotations). */
@AutoValue
@SuppressWarnings("KotlinInternal")
abstract class TestInfo {

  /**
   * The maximum amount of characters that {@link #getName()} can have.
   *
   * <p>See b/168325767 for the reason behind this. tl;dr the name is put into a Unix file with max
   * 255 characters. The surrounding constant characters take up 31 characters. The max is reduced
   * by an additional 24 characters to account for future changes.
   */
  static final int MAX_TEST_NAME_LENGTH = 200;

  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  public abstract Method getMethod();

  /**
   * The test class that is being run.
   *
   * <p>Note that this is not always the same as the class that declares {@link #getMethod()}
   * because test methods can be inherited.
   */
  public abstract Class<?> getTestClass();

  /**
   * The runtime enclosing test classes from outermost to innermost. Only relevant for JUnit5
   * {@code @Nested} test classes; empty for non-nested and JUnit4 tests.
   */
  abstract ImmutableList<Class<?>> getEnclosingTestClasses();

  /**
   * The method name to display in JUnit test names and messages (with any unambiguous Kotlin
   * {@code @JvmInline value class} mangling suffix stripped). Computed once when creating the
   * initial {@code TestInfo} and preserved across parameter/annotation copies.
   */
  abstract String getMethodName();

  // Memoized because this is called several times per test (e.g. when shortening and deduplicating
  // names and when JUnit describes the test), which adds up when there are many tests.
  @Memoized
  public String getName() {
    if (getParameters().isEmpty()) {
      return getMethodName();
    } else {
      return String.format(
          "%s[%s]",
          getMethodName(),
          FluentIterable.from(getParameters())
              .transform(TestInfoParameter::getValueInTestName)
              .join(Joiner.on(",")));
    }
  }

  abstract ImmutableList<TestInfoParameter> getParameters();

  public abstract ImmutableList<Annotation> getAnnotations();

  // Memoized because JUnit uses each test as a hash key several times (e.g. in describeChild())
  // and hashing the annotations is relatively expensive.
  @Memoized
  @Override
  public abstract int hashCode();

  @Nullable
  public final <T extends Annotation> T getAnnotation(Class<T> annotationClass) {
    for (Annotation annotation : getAnnotations()) {
      if (annotationClass.isInstance(annotation)) {
        return annotationClass.cast(annotation);
      }
    }
    return null;
  }

  final TestInfo withExtraParameters(List<TestInfoParameter> parameters) {
    return new AutoValue_TestInfo(
        getMethod(),
        getTestClass(),
        getEnclosingTestClasses(),
        getMethodName(),
        ImmutableList.<TestInfoParameter>builder()
            .addAll(this.getParameters())
            .addAll(parameters)
            .build(),
        getAnnotations());
  }

  final TestInfo withExtraAnnotation(Annotation annotation) {
    ImmutableList<Annotation> newAnnotations =
        ImmutableList.<Annotation>builder().addAll(this.getAnnotations()).add(annotation).build();
    return new AutoValue_TestInfo(
        getMethod(),
        getTestClass(),
        getEnclosingTestClasses(),
        getMethodName(),
        getParameters(),
        newAnnotations);
  }

  /**
   * Returns a new TestInfo instance with updated parameter names.
   *
   * @param parameterWithIndexToNewName A function of the parameter and its index in the {@link
   *     #getParameters()} list to the new name.
   */
  private TestInfo withUpdatedParameterNames(
      Java8BiFunction<TestInfoParameter, Integer, String> parameterWithIndexToNewName) {
    return new AutoValue_TestInfo(
        getMethod(),
        getTestClass(),
        getEnclosingTestClasses(),
        getMethodName(),
        FluentIterable.from(
                ContiguousSet.create(
                    Range.closedOpen(0, getParameters().size()), DiscreteDomain.integers()))
            .transform(parameterIndex -> {
              TestInfoParameter parameter = getParameters().get(parameterIndex);
              return parameter.withValueInTestName(
                  parameterWithIndexToNewName.apply(parameter, parameterIndex));
            })
            .toList(),
        getAnnotations());
  }

  public static TestInfo legacyCreate(
      Method method, Class<?> testClass, String name, List<Annotation> annotations) {
    return new AutoValue_TestInfo(
        method,
        testClass,
        /* enclosingTestClasses= */ ImmutableList.of(),
        getDisplayMethodName(method, testClass),
        /* parameters= */ ImmutableList.of(),
        ImmutableList.copyOf(annotations));
  }

  static TestInfo createWithoutParameters(
      Method method, Class<?> testClass, List<Annotation> annotations) {
    return createWithoutParameters(
        method, testClass, /* enclosingTestClasses= */ ImmutableList.of(), annotations);
  }

  static TestInfo createWithoutParameters(
      Method method,
      Class<?> testClass,
      ImmutableList<Class<?>> enclosingTestClasses,
      List<Annotation> annotations) {
    return new AutoValue_TestInfo(
        method,
        testClass,
        enclosingTestClasses,
        getDisplayMethodName(method, testClass),
        /* parameters= */ ImmutableList.of(),
        ImmutableList.copyOf(annotations));
  }

  private static String getDisplayMethodName(Method method, Class<?> testClass) {
    if (method.getParameterTypes().length == 0
        || !method.getName().contains("-")
        || !TestParameterInjectorInternalUtils.isKotlinClass(method.getDeclaringClass())) {
      return method.getName();
    }
    return KotlinHooksForTestParameterInjectorImpl.INSTANCE.getDisplayMethodName(method, testClass);
  }

  static ImmutableList<TestInfo> shortenNamesIfNecessary(List<TestInfo> testInfos) {
    if (FluentIterable.from(testInfos)
        .anyMatch(info -> info.getName().length() > MAX_TEST_NAME_LENGTH)) {
      int numberOfParameters = testInfos.get(0).getParameters().size();

      if (numberOfParameters == 0) {
        return ImmutableList.copyOf(testInfos);
      } else {
        Set<Integer> parameterIndicesThatNeedUpdate =
            FluentIterable.from(
                    ContiguousSet.create(
                        Range.closedOpen(0, numberOfParameters), DiscreteDomain.integers()))
                .filter(parameterIndex ->
                    FluentIterable.from(testInfos)
                        .anyMatch(info ->
                            info.getParameters().get(parameterIndex).getValueInTestName().length()
                                > getMaxCharactersPerParameter(info, numberOfParameters)))
                .toSet();

        return FluentIterable.from(testInfos)
            .transform(info ->
                info.withUpdatedParameterNames((parameter, parameterIndex) ->
                    parameterIndicesThatNeedUpdate.contains(parameterIndex)
                        ? getShortenedName(
                            parameter, getMaxCharactersPerParameter(info, numberOfParameters))
                        : info.getParameters().get(parameterIndex).getValueInTestName()))
            .toList();
      }
    } else {
      return ImmutableList.copyOf(testInfos);
    }
  }

  private static int getMaxCharactersPerParameter(TestInfo testInfo, int numberOfParameters) {
    int maxLengthOfAllParameters =
        // Subtract 2 characters for square brackets
        MAX_TEST_NAME_LENGTH - testInfo.getMethodName().length() - 2;

    // Subtract 4 characters to leave place for joining commas and the parameter index.
    return maxLengthOfAllParameters / numberOfParameters - 4;
  }

  static ImmutableList<TestInfo> deduplicateTestNames(List<TestInfo> testInfos) {
    long uniqueTestNameCount =
        FluentIterable.from(testInfos).transform(TestInfo::getName).toSet().size();
    if (testInfos.size() == uniqueTestNameCount) {
      // Return early if there are no duplicates
      return ImmutableList.copyOf(testInfos);
    } else {
      return deduplicateWithNumberPrefixes(maybeAddTypesIfDuplicate(testInfos));
    }
  }

  private static String getShortenedName(
      TestInfoParameter parameter, int maxCharactersPerParameter) {
    if (maxCharactersPerParameter < 4) {
      // Not enough characters for "..." suffix
      return String.valueOf(parameter.getIndexInValueSource() + 1);
    } else {
      String shortenedName =
          parameter.getValueInTestName().length() > maxCharactersPerParameter
              ? parameter.getValueInTestName().substring(0, maxCharactersPerParameter - 3) + "..."
              : parameter.getValueInTestName();
      return String.format("%s.%s", parameter.getIndexInValueSource() + 1, shortenedName);
    }
  }

  private static ImmutableList<TestInfo> maybeAddTypesIfDuplicate(List<TestInfo> testInfos) {
    Multimap<String, TestInfo> testNameToInfo =
        MultimapBuilder.linkedHashKeys().arrayListValues().build();
    for (TestInfo testInfo : testInfos) {
      testNameToInfo.put(testInfo.getName(), testInfo);
    }

    return FluentIterable.from(testNameToInfo.keySet())
        .transformAndConcat(testName -> {
          Collection<TestInfo> matchedInfos = testNameToInfo.get(testName);
          if (matchedInfos.size() == 1) {
            // There was only one method with this name, so no deduplication is necessary
            return matchedInfos;
          } else {
            // Found tests with duplicate test names
            int numParameters = matchedInfos.iterator().next().getParameters().size();
            ImmutableSet<Integer> indicesThatShouldGetSuffix =
                // Find parameter indices for which a suffix would allow the reader to
                // differentiate
                FluentIterable.from(
                        ContiguousSet.create(
                            Range.closedOpen(0, numParameters), DiscreteDomain.integers()))
                    .filter(parameterIndex ->
                        FluentIterable.from(matchedInfos)
                                .transform(info ->
                                    getTypeSuffix(
                                        info.getParameters().get(parameterIndex).getValue()))
                                .toSet()
                                .size()
                            > 1)
                    .toSet();

            return FluentIterable.from(matchedInfos)
                .transform(testInfo ->
                    testInfo.withUpdatedParameterNames((parameter, parameterIndex) ->
                        indicesThatShouldGetSuffix.contains(parameterIndex)
                            ? parameter.getValueInTestName() + getTypeSuffix(parameter.getValue())
                            : parameter.getValueInTestName()));
          }
        })
        .toList();
  }

  private static String getTypeSuffix(@Nullable Object value) {
    if (value == null) {
      return " (null reference)";
    } else {
      return String.format(" (%s)", value.getClass().getSimpleName());
    }
  }

  private static ImmutableList<TestInfo> deduplicateWithNumberPrefixes(
      ImmutableList<TestInfo> testInfos) {
    long uniqueTestNameCount =
        FluentIterable.from(testInfos).transform(TestInfo::getName).toSet().size();
    if (testInfos.size() == uniqueTestNameCount) {
      return ImmutableList.copyOf(testInfos);
    } else {
      // There are still duplicates, even after adding type suffixes. As a last resort: add a
      // counter to all parameters to guarantee that each case is unique.
      return FluentIterable.from(testInfos)
          .transform(testInfo ->
              testInfo.withUpdatedParameterNames((parameter, parameterIndex) ->
                  String.format(
                      "%s.%s",
                      parameter.getIndexInValueSource() + 1, parameter.getValueInTestName())))
          .toList();
    }
  }

  /**
   * Returns a version of the given string that can be shown in a test name:
   *
   * <ul>
   *   <li>Every sequence of whitespace characters (e.g. tabs and newlines) is collapsed into a
   *       single space, so that the test name fits on a single line.
   *   <li>Every other non-printable character is replaced by its Unicode escape sequence. For
   *       example, the right-to-left embedding character (U+202B) becomes a backslash followed by
   *       {@code u202b}.
   * </ul>
   */
  private static String sanitizeTestNameString(String string) {
    // Collapse whitespace first, so that it doesn't get escaped
    return escapeNonPrintableCharacters(WHITESPACE.matcher(string).replaceAll(" "));
  }

  private static String escapeNonPrintableCharacters(String string) {
    StringBuilder resultBuilder = new StringBuilder();
    for (int index = 0; index < string.length(); ) {
      int codePoint = string.codePointAt(index);
      if (isNonPrintable(codePoint)) {
        // Escape each UTF-16 code unit separately, like in Java source code
        for (char codeUnit : Character.toChars(codePoint)) {
          resultBuilder
              .append("\\u")
              .append(
                  Strings.padStart(
                      Integer.toHexString(codeUnit), /* minLength= */ 4, /* padChar= */ '0'));
        }
      } else {
        resultBuilder.appendCodePoint(codePoint);
      }
      index += Character.charCount(codePoint);
    }
    return resultBuilder.toString();
  }

  private static boolean isNonPrintable(int codePoint) {
    int type = Character.getType(codePoint);
    return type == Character.CONTROL
        // E.g. bidirectional formatting characters and zero-width spaces
        || type == Character.FORMAT
        || type == Character.LINE_SEPARATOR
        || type == Character.PARAGRAPH_SEPARATOR
        // Unpaired surrogates, because a surrogate pair is a single code point of another type
        || type == Character.SURROGATE;
  }

  @AutoValue
  abstract static class TestInfoParameter {

    /**
     * The string that represents this parameter in the test name, in which whitespace is collapsed
     * and non-printable characters are escaped.
     */
    abstract String getValueInTestName();

    @Nullable
    abstract Object getValue();

    /**
     * The index of this parameter value in the list of all values provided by the provider that
     * returned this value.
     */
    abstract int getIndexInValueSource();

    final TestInfoParameter withValueInTestName(String newValueInTestName) {
      return create(newValueInTestName, getValue(), getIndexInValueSource());
    }

    static TestInfoParameter create(
        String valueInTestName, @Nullable Object value, int indexInValueSource) {
      checkArgument(indexInValueSource >= 0);
      return new AutoValue_TestInfo_TestInfoParameter(
          sanitizeTestNameString(checkNotNull(valueInTestName)), value, indexInValueSource);
    }
  }

  /** Copy of Java8's java.util.BiFunction which is not available in older versions of the JDK */
  interface Java8BiFunction<I, J, K> {
    K apply(I a, J b);
  }
}
