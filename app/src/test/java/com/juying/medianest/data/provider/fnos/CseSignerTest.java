package com.juying.medianest.data.provider.fnos;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class CseSignerTest {
    private static final String SECRET = "test_secret_1234567890";
    private static final String API_KEY = "test_api_key_1234567890";

    @Test
    public void getQueryParityUsesSortedDecodedUtf8AndPercent20() {
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("page", "1");
        params.put("keyword", "中文 空格+plus");
        assertEquals("keyword=%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC%2Bplus&page=1",
                CseSigner.buildQuery(params));
        assertEquals("8ff39896184e76cca428578cbe454592", CseSigner.bodyHashForGet(CseSigner.buildQuery(params)));
        assertEquals("nonce=123456&timestamp=1700000000123&sign=3c7956dc087d379d6c9831031baabdb8",
                CseSigner.signDeterministic("123456", "1700000000123", "GET",
                        "/v/api/v1/item/list", params, "", SECRET, API_KEY));
    }

    @Test
    public void bodyParityUsesExactCompactUtf8Bytes() {
        String body = "{\"username\":\"测试\",\"password\":\"fake+值\",\"n\":1}";
        assertEquals(49, body.getBytes(java.nio.charset.Charset.forName("UTF-8")).length);
        assertEquals("19bba23b1d7405942086caeafc274371", CseSigner.bodyHashForBody(body));
        assertEquals("nonce=123456&timestamp=1700000000123&sign=f56bf017638b6c84b9c2871b0d7724d3",
                CseSigner.signDeterministic("123456", "1700000000123", "POST",
                        "/v/api/v1/item/list", null, body, SECRET, API_KEY));
    }

    @Test
    public void unsignedMediaPathStillNeedsNoSignature() {
        assertEquals(true, CseSigner.isUnsignedPath("/v/api/v1/media/range/guid"));
        assertEquals(false, CseSigner.isUnsignedPath("/v/api/v1/item/list"));
    }
}
