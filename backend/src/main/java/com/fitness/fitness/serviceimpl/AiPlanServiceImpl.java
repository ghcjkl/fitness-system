package com.fitness.fitness.serviceimpl;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.AiPlan;
import com.fitness.fitness.entity.AiPlanAdopt;
import com.fitness.fitness.entity.Diet;
import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.entity.Sport;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.AiPlanAdoptMapper;
import com.fitness.fitness.mapper.AiPlanMapper;
import com.fitness.fitness.mapper.DietMapper;
import com.fitness.fitness.mapper.SportMapper;
import com.fitness.fitness.service.AiPlanService;
import com.fitness.fitness.service.HealthRecordService;
import com.fitness.fitness.util.AiHttpUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AiPlanServiceImpl implements AiPlanService {
    private static final String DIET = "DIET";
    private static final String SPORT = "SPORT";
    // 采纳只认结构化方案，老方案没有 plan_json 时提示重新生成
    private static final String PLAN_MISSING = "该方案缺少结构化数据，请重新生成方案后再采纳";
    // 食材克数统计：50g / 200克 / 250ml
    private static final Pattern GRAM = Pattern.compile("([\\d.]+)\\s*(?:g|克|ml|毫升)");

    @Autowired
    private AiPlanMapper aiPlanMapper;
    @Autowired
    private AiPlanAdoptMapper adoptMapper;
    @Autowired
    private DietMapper dietMapper;
    @Autowired
    private SportMapper sportMapper;
    @Autowired
    private AiHttpUtil aiHttpUtil;
    @Autowired
    private HealthRecordService healthRecordService;

    @Override
    public Map<String, Object> generate(String type, String remark, Long userId) {
        String planType = normalize(type);
        HealthRecord record = healthRecordService.getByUserId(userId);
        if (record == null) {
            throw new BusinessException("请先填写健康档案，再生成个性化方案");
        }

        Map<String, Object> param = new HashMap<>();
        param.put("health", record);
        if (remark != null && !remark.isBlank()) {
            param.put("remark", remark);
        }

        String uri = DIET.equals(planType) ? "/rag/plan/diet" : "/rag/plan/sport";
        Map<String, Object> aiResult = aiHttpUtil.postAi(uri, param);
        if (aiResult == null || aiResult.get("answer") == null) {
            throw new BusinessException("AI 服务返回结果异常");
        }

        AiPlan plan = new AiPlan();
        plan.setUserId(userId);
        plan.setPlanType(planType);
        plan.setContent(aiResult.get("answer").toString());
        // 结构化方案随文本一起落库，采纳时直接读结构，不再解析文本
        Object struct = aiResult.get("plan");
        if (struct != null) {
            plan.setPlanJson(JSONUtil.toJsonStr(struct));
        }
        Object sources = aiResult.get("sources");
        if (sources != null) {
            plan.setSources(JSONUtil.toJsonStr(sources));
        }
        // 记录方案由大模型还是模板生成，前端据此展示角标
        Object engine = aiResult.get("engine");
        if (engine != null && !engine.toString().isBlank()) {
            plan.setEngine(engine.toString());
        }
        plan.setCreateTime(LocalDateTime.now());
        aiPlanMapper.insert(plan);

        Map<String, Object> result = new HashMap<>(aiResult);
        result.put("planId", plan.getId());
        result.put("planType", planType);
        result.put("createTime", plan.getCreateTime().toString());
        return result;
    }

    @Override
    public AiPlan latest(String type, Long userId) {
        String planType = normalize(type);
        AiPlan plan = aiPlanMapper.selectOne(Wrappers.<AiPlan>lambdaQuery()
                .eq(AiPlan::getUserId, userId)
                .eq(AiPlan::getPlanType, planType)
                .orderByDesc(AiPlan::getCreateTime)
                .last("LIMIT 1"));
        if (plan != null) {
            plan.setAdoptedToday(adoptMapper.selectCount(Wrappers.<AiPlanAdopt>lambdaQuery()
                    .eq(AiPlanAdopt::getPlanId, plan.getId())
                    .eq(AiPlanAdopt::getRecordDate, LocalDate.now())) > 0);
        }
        return plan;
    }

    @Override
    public Page<AiPlan> history(String type, Long pageNum, Long pageSize, Long userId) {
        String planType = normalize(type);
        Page<AiPlan> page = new Page<>(pageNum, pageSize);
        return aiPlanMapper.selectPage(page, Wrappers.<AiPlan>lambdaQuery()
                .eq(AiPlan::getUserId, userId)
                .eq(AiPlan::getPlanType, planType)
                .orderByDesc(AiPlan::getCreateTime));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adopt(Long id, Long userId) {
        AiPlan plan = aiPlanMapper.selectById(id);
        if (plan == null || !plan.getUserId().equals(userId)) {
            throw new BusinessException("方案不存在或无权操作");
        }
        LocalDate today = LocalDate.now();
        // 同一方案同一天只能采纳一次
        boolean adopted = adoptMapper.selectCount(Wrappers.<AiPlanAdopt>lambdaQuery()
                .eq(AiPlanAdopt::getPlanId, id)
                .eq(AiPlanAdopt::getRecordDate, today)) > 0;
        if (adopted) {
            throw new BusinessException("该方案今天已采纳，请勿重复添加");
        }

        Map<String, Object> result = DIET.equals(plan.getPlanType())
                ? adoptDiet(plan, userId) : adoptSport(plan, userId);
        result.put("planType", plan.getPlanType());

        // 休息日没有写入记录，不需要占用当天的采纳标记
        if (result.get("added") instanceof Number number && number.intValue() > 0) {
            AiPlanAdopt mark = new AiPlanAdopt();
            mark.setPlanId(id);
            mark.setUserId(userId);
            mark.setRecordDate(today);
            mark.setCreateTime(LocalDateTime.now());
            try {
                adoptMapper.insert(mark);
            } catch (DuplicateKeyException e) {
                // 并发重复提交：回滚已写入的记录
                throw new BusinessException("该方案今天已采纳，请勿重复添加");
            }
        }
        return result;
    }

    //饮食方案：每个餐次生成一条今日饮食记录，宏量营养素按餐次占比拆分。
    private Map<String, Object> adoptDiet(AiPlan plan, Long userId) {
        JSONObject struct = parsePlanJson(plan);
        JSONObject targets = struct.getJSONObject("targets");
        int kcalTarget = targets == null ? 0 : targets.getInt("calories", 0);
        int proteinTarget = targets == null ? 0 : targets.getInt("protein", 0);
        int fatTarget = targets == null ? 0 : targets.getInt("fat", 0);
        int carbTarget = targets == null ? 0 : targets.getInt("carbs", 0);

        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now();
        List<Diet> records = new ArrayList<>();
        JSONArray meals = struct.getJSONArray("meals");
        if (meals != null) {
            for (int i = 0; i < meals.size(); i++) {
                JSONObject meal = meals.getJSONObject(i);
                String name = meal == null ? null : meal.getStr("name");
                if (name == null || name.isBlank()) continue;
                List<String> items = new ArrayList<>();
                JSONArray itemArray = meal.getJSONArray("items");
                if (itemArray != null) {
                    for (int j = 0; j < itemArray.size(); j++) {
                        String item = itemArray.getStr(j);
                        if (item != null && !item.isBlank()) items.add(item.trim());
                    }
                }
                addDietRecord(records, userId, name,
                        // 营养占比限定在 0-100，防止异常数值放大营养目标
                        Math.min(Math.max(meal.getInt("pct", 0), 0), 100),
                        meal.getDouble("kcal", 0D), items,
                        proteinTarget, fatTarget, carbTarget, today, now);
            }
        }

        if (records.isEmpty()) {
            throw new BusinessException("方案中没有可采纳的餐次内容");
        }
        records.forEach(dietMapper::insert);
        Map<String, Object> result = new HashMap<>();
        result.put("added", records.size());
        result.put("message", "已添加 " + records.size() + " 条今日饮食记录"
                + (kcalTarget > 0 ? "，目标 " + kcalTarget + " kcal" : ""));
        return result;
    }

    //运动方案：只取今天对应星期的那一条安排，分钟数与消耗热量由 Python 算好。
    private Map<String, Object> adoptSport(AiPlan plan, Long userId) {
        JSONObject struct = parsePlanJson(plan);
        LocalDate today = LocalDate.now();
        String weekDay = chineseWeekday(today);
        JSONObject target = findDay(struct.getJSONArray("days"), weekDay);
        if (target == null) {
            throw new BusinessException("方案中没有找到" + weekDay + "的训练安排");
        }
        String activity = target.getStr("text", "").trim();
        int minutes = target.getInt("minutes", 0);

        Map<String, Object> result = new HashMap<>();
        if (minutes <= 0) {
            result.put("added", 0);
            result.put("message", weekDay + "是休息日：" + activity + "，无需添加记录");
            return result;
        }
        int kcal = target.getInt("kcal", 0);
        Sport sport = new Sport();
        sport.setUserId(userId);
        sport.setSportType(resolveSportType(activity));
        sport.setExerciseName(cut(activity, 100));
        sport.setDuration(minutes);
        sport.setConsumeCalorie(kcal > 0 ? (double) kcal : null);
        sport.setRemark("来自 AI 方案");
        sport.setRecordDate(today);
        sport.setCreateTime(LocalDateTime.now());
        sportMapper.insert(sport);

        result.put("added", 1);
        result.put("message", "已添加今日运动记录：" + cut(activity, 40));
        return result;
    }

    //从每周安排里取当天的一条，休息日返回 minutes=0 的条目
    private JSONObject findDay(JSONArray days, String weekDay) {
        if (days == null) {
            return null;
        }
        for (int i = 0; i < days.size(); i++) {
            JSONObject day = days.getJSONObject(i);
            if (day != null && weekDay.equals(day.getStr("day"))) {
                return day;
            }
        }
        return null;
    }

    private JSONObject parsePlanJson(AiPlan plan) {
        String json = plan.getPlanJson();
        if (json != null && !json.isBlank()) {
            try {
                JSONObject struct = JSONUtil.parseObj(json);
                if (!struct.isEmpty()) {
                    return struct;
                }
            } catch (Exception ignored) {
                // JSON 损坏与缺失同样处理
            }
        }
        throw new BusinessException(PLAN_MISSING);
    }

    private void addDietRecord(List<Diet> records, Long userId, String meal, int pct, double kcal,
                               List<String> items, int proteinTarget, int fatTarget, int carbTarget,
                               LocalDate date, LocalDateTime now) {
        if (meal == null || items.isEmpty()) return;
        Diet diet = new Diet();
        diet.setUserId(userId);
        diet.setMealType(meal);
        diet.setFoodName(cut(String.join("、", items), 100));
        diet.setIntake(sumGrams(String.join(" ", items)));
        diet.setCalorie(kcal);
        diet.setProtein(proteinTarget > 0 ? round1(proteinTarget * pct / 100.0) : null);
        diet.setFat(fatTarget > 0 ? round1(fatTarget * pct / 100.0) : null);
        diet.setCarb(carbTarget > 0 ? round1(carbTarget * pct / 100.0) : null);
        diet.setRecordDate(date);
        diet.setCreateTime(now);
        records.add(diet);
    }

    private String resolveSportType(String activity) {
        if (activity.contains("间歇")) return "间歇训练";
        if (activity.contains("力量")) return "力量训练";
        if (activity.contains("有氧")) return "有氧";
        if (activity.contains("太极") || activity.contains("八段锦")) return "养生";
        if (activity.contains("恢复") || activity.contains("拉伸") || activity.contains("休息")) return "拉伸恢复";
        return "运动";
    }

    private String chineseWeekday(LocalDate date) {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[date.getDayOfWeek().getValue() - 1];
    }

    //粗略统计食材克数，ml 按 1:1 视为克。
    private double sumGrams(String text) {
        Matcher matcher = GRAM.matcher(text);
        double total = 0;
        while (matcher.find()) {
            try {
                total += Double.parseDouble(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // 跳过无法解析的数值
            }
        }
        return round1(total);
    }

    private double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private String cut(String text, int max) {
        // 边界保护：非正数上限直接返回空串，避免 substring(0, -1) 越界
        if (text == null || max <= 0) return "";
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private String normalize(String type) {
        if (type == null || type.isBlank()) {
            throw new BusinessException("方案类型不能为空");
        }
        String planType = type.trim().toUpperCase();
        if (!DIET.equals(planType) && !SPORT.equals(planType)) {
            throw new BusinessException("方案类型只支持 diet 或 sport");
        }
        return planType;
    }
}
