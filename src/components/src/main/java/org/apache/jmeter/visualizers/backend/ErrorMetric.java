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

import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.apache.jmeter.report.utils.MetricUtils;
import org.apache.jmeter.samplers.SampleResult;

/**
 * Object representing an error by a response code and response message
 * @since 3.3
 */
public class ErrorMetric {

    /**
     * Error code of a sample result, by example : "400"
     */
    private String responseCode = ""; // Never return null

    /**
     * HTTP status code of a sample result.
     * It is kept even when an assertion fails and {@link #responseCode} is replaced by {@code ASSERTION_FAILED}.
     */
    private String rawResponseCode = ""; // Never return null

    /**
     * Error response message of a sample result, , by example : "bad request"
     */
    private String responseMessage = ""; // Never return null

    /**
     * Error response body of a sample result
     */
    private String responseBody = ""; // Never return null

    /**
     * Error request header of a sample result
     */
    private String requestHeader = ""; // Never return null

    /**
     * Error sample data of a sample result
     */
    private String sampleData = ""; // Never return null

    public ErrorMetric() {
    }

    public ErrorMetric(SampleResult result) {
        responseBody = StringUtils.defaultString(result.getResponseDataAsString());
        requestHeader = StringUtils.defaultString(result.getRequestHeaders());
        sampleData = StringUtils.defaultString(result.getSamplerData());
        rawResponseCode = StringUtils.defaultString(result.getResponseCode());
        if (MetricUtils.isSuccessCode(responseCode) ||
                (StringUtils.isEmpty(responseCode) &&
                        !StringUtils.isEmpty(result.getFirstAssertionFailureMessage()))) {
            responseCode = MetricUtils.ASSERTION_FAILED;
            responseMessage = StringUtils.defaultString(result.getFirstAssertionFailureMessage());
        } else {
            responseCode = rawResponseCode;
            responseMessage = StringUtils.defaultString(result.getResponseMessage());
        }
    }

    /**
     * @return the response code , '0' if the code is empty
     */
    public String getResponseCode() {
        if (responseCode.isEmpty()) {
            return "0";
        } else {
            return responseCode.trim();
        }
    }

    /**
     * @return the response message, 'none' if the code is empty
     */
    public String getResponseMessage() {
        if (responseMessage == null || responseMessage.isEmpty()) {
            return "None";
        } else {
            return responseMessage.trim();
        }
    }

    /**
     * @return the HTTP status code, '0' if the code is empty
     */
    public String getRawResponseCode() {
        if (rawResponseCode == null || rawResponseCode.isEmpty()) {
            return "0";
        } else {
            return rawResponseCode.trim();
        }
    }

    /**
     * @return the response body, 'None' if it is empty
     */
    public String getResponseBody() {
        if (responseBody == null || responseBody.isEmpty()) {
            return "None";
        } else {
            return responseBody.trim();
        }
    }

    /**
     * @return the request headers, 'None' if they are empty
     */
    public String getRequestHeader() {
        if (requestHeader == null || requestHeader.isEmpty()) {
            return "None";
        } else {
            return requestHeader.trim();
        }
    }

    /**
     * @return the sampler data, 'None' if it is empty
     */
    public String getSampleData() {
        if (sampleData == null || sampleData.isEmpty()) {
            return "None";
        } else {
            return sampleData.trim();
        }
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof ErrorMetric)) {
            return false;
        }

        ErrorMetric otherError = (ErrorMetric) other;
        return getResponseCode().equalsIgnoreCase(otherError.getResponseCode())
                && getResponseMessage().equalsIgnoreCase(otherError.getResponseMessage());

    }

    @Override
    public int hashCode() {
        int hash = 1;
        hash = 31 * hash + getResponseCode().toLowerCase(Locale.ROOT).hashCode();
        hash = 31 * hash + getResponseMessage().toLowerCase(Locale.ROOT).hashCode();
        return hash;
    }

}
