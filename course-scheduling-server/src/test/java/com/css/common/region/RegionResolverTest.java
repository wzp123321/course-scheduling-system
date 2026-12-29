package com.css.common.region;

import com.css.support.AbstractApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 家庭住址省市区解析（预制行政区划）：三级全命中才返回，否则返回 null。 */
class RegionResolverTest extends AbstractApiTest {

    @Autowired
    private RegionResolver regionResolver;

    @Test
    void resolvesProvinceCityDistrictAndDetail() {
        ResolvedAddress r = regionResolver.resolve("浙江省杭州市西湖区文三路100号");
        assertNotNull(r);
        assertEquals("330000", r.provinceCode());
        assertEquals("浙江省", r.provinceName());
        assertEquals("330100", r.cityCode());
        assertEquals("杭州市", r.cityName());
        assertEquals("330106", r.districtCode());
        assertEquals("西湖区", r.districtName());
        assertEquals("文三路100号", r.detail());
    }

    @Test
    void resolvesMunicipalityAndProvinceAlias() {
        ResolvedAddress beijing = regionResolver.resolve("北京市 海淀区中关村大街1号");
        assertNotNull(beijing);
        assertEquals("110000", beijing.provinceCode());
        assertEquals("110000", beijing.cityCode());
        assertEquals("110108", beijing.districtCode());
        assertEquals("海淀区", beijing.districtName());

        ResolvedAddress guangxi = regionResolver.resolve("广西南宁市青秀区民族大道1号");
        assertNotNull(guangxi);
        assertEquals("450000", guangxi.provinceCode());
        assertEquals("广西壮族自治区", guangxi.provinceName());
        assertEquals("南宁市", guangxi.cityName());
        assertEquals("青秀区", guangxi.districtName());
    }

    @Test
    void returnsNullWhenAnyLevelMissing() {
        assertNull(regionResolver.resolve(""));
        assertNull(regionResolver.resolve("示例地址"));
        assertNull(regionResolver.resolve("杭州市西湖区文三路100号"));
        assertNull(regionResolver.resolve("浙江省杭州市文三路100号"));
    }
}
