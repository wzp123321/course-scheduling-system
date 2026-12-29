package com.css.common.region;

import com.css.common.region.entity.Region;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 家庭住址省市区解析：依据预制行政区划表逐级匹配省 → 市 → 区县。
 * 三级全部命中才返回解析结果，任一级缺失返回 null（导入时拒绝该行）。
 */
@Service
public class RegionResolver {

    private static final Map<String, String> PROVINCE_ALIASES = Map.of(
            "内蒙古", "内蒙古自治区",
            "广西", "广西壮族自治区",
            "西藏", "西藏自治区",
            "宁夏", "宁夏回族自治区",
            "新疆", "新疆维吾尔自治区",
            "黑龙江", "黑龙江省"
    );

    private final RegionMapper regionMapper;
    private volatile Index index;

    public RegionResolver(RegionMapper regionMapper) {
        this.regionMapper = regionMapper;
    }

    public ResolvedAddress resolve(String address) {
        if (address == null || address.isBlank()) {
            return null;
        }
        String text = normalize(address);
        Index data = index();
        if (data.provinces.isEmpty()) {
            return null;
        }
        NameMatch province = matchLongest(data.provinces, text);
        if (province == null) {
            return null;
        }
        String afterProvince = text.substring(province.length());
        Map<String, Region> cities = data.citiesByParent.getOrDefault(province.region().getCode(), Map.of());
        NameMatch city = matchLongest(cities, afterProvince);
        String afterCity;
        if (city == null) {
            // 直辖市 / 港澳的市级为与省同名的虚拟节点，地址中通常省略，直接取该虚拟节点
            Region virtual = cities.get(province.region().getName());
            if (virtual == null) {
                return null;
            }
            city = new NameMatch(virtual, 0);
            afterCity = afterProvince;
        } else {
            afterCity = afterProvince.substring(city.length());
        }
        Map<String, Region> districts = data.districtsByParent.getOrDefault(city.region().getCode(), Map.of());
        NameMatch district = matchLongest(districts, afterCity);
        if (district == null) {
            return null;
        }
        return new ResolvedAddress(
                province.region().getCode(), province.region().getName(),
                city.region().getCode(), city.region().getName(),
                district.region().getCode(), district.region().getName(),
                afterCity.substring(district.length()));
    }

    private Index index() {
        Index current = index;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (index != null) {
                return index;
            }
            Map<String, Region> provinces = new HashMap<>();
            Map<String, Map<String, Region>> citiesByParent = new HashMap<>();
            Map<String, Map<String, Region>> districtsByParent = new HashMap<>();
            for (Region region : regionMapper.selectList(null)) {
                if (region.getLevel() == 1) {
                    provinces.put(region.getName(), region);
                    String alias = aliasOf(region.getName());
                    if (alias != null) {
                        provinces.put(alias, region);
                    }
                } else if (region.getLevel() == 2) {
                    citiesByParent.computeIfAbsent(region.getParentCode(), k -> new HashMap<>())
                            .put(region.getName(), region);
                } else if (region.getLevel() == 3) {
                    districtsByParent.computeIfAbsent(region.getParentCode(), k -> new HashMap<>())
                            .put(region.getName(), region);
                }
            }
            index = new Index(provinces, citiesByParent, districtsByParent);
            return index;
        }
    }

    private static String aliasOf(String provinceName) {
        for (Map.Entry<String, String> entry : PROVINCE_ALIASES.entrySet()) {
            if (entry.getValue().equals(provinceName)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static String normalize(String address) {
        String text = address.replaceAll("[\\s\\u3000]+", "");
        return text.startsWith("中国") ? text.substring(2) : text;
    }

    private static NameMatch matchLongest(Map<String, Region> byName, String text) {
        List<String> names = new ArrayList<>(byName.keySet());
        names.sort(Comparator.comparingInt(String::length).reversed());
        for (String name : names) {
            if (text.startsWith(name)) {
                return new NameMatch(byName.get(name), name.length());
            }
        }
        return null;
    }

    private record Index(
            Map<String, Region> provinces,
            Map<String, Map<String, Region>> citiesByParent,
            Map<String, Map<String, Region>> districtsByParent
    ) {
    }

    private record NameMatch(Region region, int length) {
    }
}
