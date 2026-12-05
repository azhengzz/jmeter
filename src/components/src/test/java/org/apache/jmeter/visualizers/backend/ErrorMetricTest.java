/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to you under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.jmeter.visualizers.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.apache.jmeter.assertions.AssertionResult;
import org.apache.jmeter.report.utils.MetricUtils;
import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.Test;

public class ErrorMetricTest {

    @Test
    public void keepsHttpStatusAndDetailsOnPlainFailure() {
        SampleResult result = new SampleResult();
        result.setResponseCode("500");
        result.setResponseMessage("Internal Server Error");
        result.setResponseData("<html>boom</html>", "UTF-8");
        result.setRequestHeaders("GET /x HTTP/1.1\r\nHost: h\r\n");
        result.setSamplerData("GET /x");

        ErrorMetric error = new ErrorMetric(result);

        assertEquals("500", error.getResponseCode());
        assertEquals("500", error.getRawResponseCode());
        assertEquals("Internal Server Error", error.getResponseMessage());
        assertEquals("<html>boom</html>", error.getResponseBody());
        assertEquals("GET /x HTTP/1.1\r\nHost: h", error.getRequestHeader());
        assertEquals("GET /x", error.getSampleData());
    }

    @Test
    public void keepsHttpStatusWhenAssertionFails() {
        SampleResult result = new SampleResult();
        result.setResponseCode("200");
        result.setResponseMessage("OK");
        result.setResponseData("{\"ok\":false}", "UTF-8");
        result.setRequestHeaders("POST /api HTTP/1.1\r\n");
        result.setSamplerData("POST /api");
        result.setSuccessful(false);
        AssertionResult assertionResult = new AssertionResult("CheckValue");
        assertionResult.setFailure(true);
        assertionResult.setFailureMessage("expected true but was false");
        result.addAssertionResult(assertionResult);

        ErrorMetric error = new ErrorMetric(result);

        assertEquals(MetricUtils.ASSERTION_FAILED, error.getResponseCode());
        assertEquals("200", error.getRawResponseCode());
        assertEquals("expected true but was false", error.getResponseMessage());
        assertEquals("{\"ok\":false}", error.getResponseBody());
        assertEquals("POST /api HTTP/1.1", error.getRequestHeader());
        assertEquals("POST /api", error.getSampleData());
    }

    @Test
    public void returnsSafeDefaultsForEmptyResult() {
        ErrorMetric error = new ErrorMetric(new SampleResult());

        // A null samplerData must not leak as "null" text
        assertEquals("0", error.getResponseCode());
        assertEquals("0", error.getRawResponseCode());
        assertEquals("None", error.getResponseMessage());
        assertEquals("None", error.getResponseBody());
        assertEquals("None", error.getRequestHeader());
        assertEquals("None", error.getSampleData());
    }

    @Test
    public void hashCodeIsConsistentWithEquals() {
        SampleResult first = new SampleResult();
        first.setResponseCode("500");
        first.setResponseMessage("err");
        first.setResponseData("A", "UTF-8");

        SampleResult second = new SampleResult();
        second.setResponseCode("500");
        second.setResponseMessage("err");
        second.setResponseData("B", "UTF-8");

        ErrorMetric firstError = new ErrorMetric(first);
        ErrorMetric secondError = new ErrorMetric(second);

        // Details differ, but equals() only compares code and message, so hashing must agree.
        assertEquals(firstError, secondError);
        assertEquals(firstError.hashCode(), secondError.hashCode());
        assertNotEquals(firstError.getResponseBody(), secondError.getResponseBody());
    }
}
