<template>
	<view class="page-container">
		<TimeBackground />
		<view class="custom-nav">
			<view class="nav-side nav-back" hover-class="nav-back--pressed" @click="goBack">
				<up-icon name="arrow-left" size="21" color="#1a1a1a"></up-icon>
			</view>
			<text class="nav-title">个人资料</text>
			<view class="nav-side"></view>
		</view>
		<view class="profile-card glass-card">
			<view class="profile-glow"></view>
			<view class="avatar-wrap" :class="{ uploading: avatarUploading, editable: isEditing }" @click="handleAvatarClick">
				<image v-if="avatarDisplayUrl" class="avatar-image" :src="avatarDisplayUrl" mode="aspectFill"></image>
				<up-icon v-else name="account-fill" size="58" color="var(--a3-primary)"></up-icon>
				<view class="avatar-edit-badge" :class="{ preview: !isEditing }">
					<up-icon :name="avatarUploading ? 'reload' : (isEditing ? 'camera-fill' : 'eye')" size="14" color="#ffffff"></up-icon>
				</view>
			</view>
			<text class="nickname">{{ form.nickname || '未填写昵称' }}</text>
			<text class="profile-meta">{{ profileMetaText }}</text>
			<view class="avatar-hint">
				<up-icon :name="isEditing ? 'camera' : 'eye'" size="13" color="#7f8d9c"></up-icon>
				<text>{{ isEditing ? '点击头像可更换照片' : '点击头像查看大图' }}</text>
			</view>

			<view v-if="!isEditing" class="edit-profile-button" hover-class="edit-profile-button--pressed"
				@click="startEdit">
				<up-icon name="edit-pen" size="16" color="#ffffff"></up-icon>
				<text>编辑个人资料</text>
			</view>
			<view v-else class="editing-badge">
				<view class="editing-dot"></view>
				<text>资料编辑中</text>
			</view>
		</view>

		<view class="form-card glass-card">
			<view class="info-card-heading">
				<view class="info-card-icon basic"><up-icon name="account-fill" size="17" color="#4f7df3"></up-icon></view>
				<text class="info-card-title">基础信息</text>
			</view>
			<view class="field-row">
				<text class="field-label">昵称</text>
				<input v-if="isEditing" class="field-input" v-model="form.nickname" placeholder="请输入昵称" />
				<text v-else class="field-value">{{ form.nickname || '未填写' }}</text>
			</view>

			<view class="field-row">
				<text class="field-label">出生日期</text>
				<picker v-if="isEditing" mode="date" :value="form.birthDate" @change="handleBirthDateChange">
					<view class="picker-value">{{ form.birthDate || '请选择出生日期' }}</view>
				</picker>
				<text v-else class="field-value">{{ form.birthDate || '未填写' }}</text>
			</view>

			<view class="field-row">
				<text class="field-label">年龄</text>
				<text class="field-value">{{ ageText }}</text>
			</view>

			<view class="field-row">
				<text class="field-label">性别</text>
				<picker v-if="isEditing" :range="genderOptions" :value="genderIndex" @change="handleGenderChange">
					<view class="picker-value">{{ form.gender || '请选择性别' }}</view>
				</picker>
				<text v-else class="field-value">{{ form.gender || '未填写' }}</text>
			</view>

			<view class="field-row">
				<text class="field-label">城市</text>
				<view v-if="isEditing" class="multi-picker">
					<picker :range="provinceOptions" :value="provinceIndex" @change="handleProvinceChange">
						<view class="picker-chip">{{ form.province || '选择省份' }}</view>
					</picker>
					<picker :range="cityOptions" :value="cityIndex" @change="handleCityChange">
						<view class="picker-chip">{{ form.city || '选择市/区' }}</view>
					</picker>
				</view>
				<text v-else class="field-value">{{ locationDisplay }}</text>
			</view>
		</view>

		<view class="form-card study-card glass-card">
			<view class="info-card-heading">
				<view class="info-card-icon study"><up-icon name="bookmark" size="17" color="#3d9985"></up-icon></view>
				<text class="info-card-title">学习信息</text>
			</view>
			<view class="field-row">
				<text class="field-label">学校</text>
				<view v-if="isEditing" class="school-editor">
					<picker :range="schoolStageOptions" :value="schoolStageIndex" @change="handleSchoolStageChange">
						<view class="picker-chip">{{ form.schoolStage || '选择学段' }}</view>
					</picker>
					<input class="school-input" v-model="form.schoolName" placeholder="请输入学校名称" />
				</view>
				<text v-else class="field-value">{{ schoolDisplay }}</text>
			</view>

			<view class="field-row">
				<text class="field-label">年级</text>
				<picker v-if="isEditing" :range="gradeOptions" :value="gradeIndex" @change="handleGradeChange">
					<view class="picker-value">{{ form.grade || '请选择年级' }}</view>
				</picker>
				<text v-else class="field-value">{{ form.grade || '未填写' }}</text>
			</view>

			<view v-if="requiresMajor" class="field-row">
				<text class="field-label">专业</text>
				<input v-if="isEditing" class="field-input" v-model="form.major" placeholder="请输入专业" />
				<text v-else class="field-value">{{ form.major || '未填写' }}</text>
			</view>

			<view class="field-row">
				<text class="field-label">日均可投入时间</text>
				<view v-if="isEditing" class="time-editor">
					<picker :range="hourOptions" :value="hourIndex" @change="handleHourChange">
						<view class="time-picker">{{ selectedHourText }}</view>
					</picker>
					<picker :range="minuteOptions" :value="minuteIndex" @change="handleMinuteChange">
						<view class="time-picker">{{ selectedMinuteText }}</view>
					</picker>
				</view>
				<text v-else class="field-value">{{ availableStudyTimeText }}</text>
			</view>

			<view class="preference-block">
				<text class="field-label">学习偏好</text>
				<view v-if="isEditing" class="preference-options">
					<view v-for="item in preferenceOptions" :key="item"
						class="preference-option"
						:class="{ selected: form.learningPreference.includes(item) }"
						@click="togglePreference(item)">
						{{ item }}
					</view>
				</view>
				<view v-else class="tag-row">
					<text class="tag" v-for="item in form.learningPreference" :key="item">{{ item }}</text>
					<text v-if="!form.learningPreference.length" class="field-value">未选择</text>
				</view>
			</view>
		</view>

		<view v-if="isEditing" class="edit-actions">
			<view class="action-button cancel-action" hover-class="action-button--pressed" @click="cancelEdit">
				<up-icon name="close" size="17" color="#687786"></up-icon>
				<text>取消</text>
			</view>
			<view class="action-button save-action" hover-class="action-button--pressed" @click="saveProfile">
				<up-icon name="checkmark" size="18" color="#ffffff"></up-icon>
				<text>保存资料</text>
			</view>
		</view>
	</view>
</template>

<script setup>
	import {
		computed,
		reactive,
		ref
	} from 'vue';
	import {
		onShow
	} from '@dcloudio/uni-app';
	import {
		getUserProfileApi,
		updateUserProfileApi,
		uploadUserAvatarApi
	} from '@/api/user.js';
	import { BASE_URL } from '@/api/request.js';
	import { getAvatarVersion, markAvatarUpdated } from '@/utils/avatar.js';
	import {
		buildPersonalProfile
	} from '@/utils/profileMock.js';
	import TimeBackground from '@/components/TimeBackground.vue';

	const genderOptions = ['男', '女', '暂时保密'];
	const preferenceOptions = [
		'图解学习',
		'视频讲解',
		'案例驱动',
		'练习巩固',
		'项目实践',
		'逐步引导',
		'先总览后细节',
		'错题复盘',
		'思维导图',
		'对比表格',
		'高频反馈',
		'安静专注'
	];
	const cityMap = {
		'北京市': ['东城区', '西城区', '朝阳区', '海淀区', '丰台区', '通州区', '昌平区', '大兴区'],
		'天津市': ['和平区', '河西区', '南开区', '滨海新区', '西青区', '津南区', '武清区'],
		'河北省': ['石家庄市', '唐山市', '秦皇岛市', '邯郸市', '邢台市', '保定市', '张家口市', '承德市', '沧州市', '廊坊市', '衡水市'],
		'山西省': ['太原市', '大同市', '阳泉市', '长治市', '晋城市', '朔州市', '晋中市', '运城市', '忻州市', '临汾市', '吕梁市'],
		'内蒙古自治区': ['呼和浩特市', '包头市', '乌海市', '赤峰市', '通辽市', '鄂尔多斯市', '呼伦贝尔市', '巴彦淖尔市', '乌兰察布市'],
		'辽宁省': ['沈阳市', '大连市', '鞍山市', '抚顺市', '本溪市', '丹东市', '锦州市', '营口市', '阜新市', '辽阳市', '盘锦市', '铁岭市', '朝阳市', '葫芦岛市'],
		'吉林省': ['长春市', '吉林市', '四平市', '辽源市', '通化市', '白山市', '松原市', '白城市', '延边朝鲜族自治州'],
		'黑龙江省': ['哈尔滨市', '齐齐哈尔市', '鸡西市', '鹤岗市', '双鸭山市', '大庆市', '伊春市', '佳木斯市', '七台河市', '牡丹江市', '黑河市', '绥化市'],
		'上海市': ['黄浦区', '徐汇区', '长宁区', '静安区', '普陀区', '虹口区', '杨浦区', '闵行区', '宝山区', '浦东新区', '嘉定区', '松江区'],
		'江苏省': ['南京市', '无锡市', '徐州市', '常州市', '苏州市', '南通市', '连云港市', '淮安市', '盐城市', '扬州市', '镇江市', '泰州市', '宿迁市'],
		'浙江省': ['杭州市', '宁波市', '温州市', '嘉兴市', '湖州市', '绍兴市', '金华市', '衢州市', '舟山市', '台州市', '丽水市'],
		'安徽省': ['合肥市', '芜湖市', '蚌埠市', '淮南市', '马鞍山市', '淮北市', '铜陵市', '安庆市', '黄山市', '滁州市', '阜阳市', '宿州市', '六安市', '亳州市', '池州市', '宣城市'],
		'福建省': ['福州市', '厦门市', '莆田市', '三明市', '泉州市', '漳州市', '南平市', '龙岩市', '宁德市'],
		'江西省': ['南昌市', '景德镇市', '萍乡市', '九江市', '新余市', '鹰潭市', '赣州市', '吉安市', '宜春市', '抚州市', '上饶市'],
		'山东省': ['济南市', '青岛市', '淄博市', '枣庄市', '东营市', '烟台市', '潍坊市', '济宁市', '泰安市', '威海市', '日照市', '临沂市', '德州市', '聊城市', '滨州市', '菏泽市'],
		'河南省': ['郑州市', '开封市', '洛阳市', '平顶山市', '安阳市', '鹤壁市', '新乡市', '焦作市', '濮阳市', '许昌市', '漯河市', '三门峡市', '南阳市', '商丘市', '信阳市', '周口市', '驻马店市'],
		'湖北省': ['武汉市', '黄石市', '十堰市', '宜昌市', '襄阳市', '鄂州市', '荆门市', '孝感市', '荆州市', '黄冈市', '咸宁市', '随州市', '恩施土家族苗族自治州'],
		'湖南省': ['长沙市', '株洲市', '湘潭市', '衡阳市', '邵阳市', '岳阳市', '常德市', '张家界市', '益阳市', '郴州市', '永州市', '怀化市', '娄底市', '湘西土家族苗族自治州'],
		'广东省': ['广州市', '深圳市', '珠海市', '汕头市', '佛山市', '韶关市', '湛江市', '肇庆市', '江门市', '茂名市', '惠州市', '梅州市', '汕尾市', '河源市', '阳江市', '清远市', '东莞市', '中山市', '潮州市', '揭阳市', '云浮市'],
		'广西壮族自治区': ['南宁市', '柳州市', '桂林市', '梧州市', '北海市', '防城港市', '钦州市', '贵港市', '玉林市', '百色市', '贺州市', '河池市', '来宾市', '崇左市'],
		'海南省': ['海口市', '三亚市', '三沙市', '儋州市'],
		'重庆市': ['渝中区', '江北区', '沙坪坝区', '九龙坡区', '南岸区', '北碚区', '渝北区', '巴南区', '两江新区'],
		'四川省': ['成都市', '自贡市', '攀枝花市', '泸州市', '德阳市', '绵阳市', '广元市', '遂宁市', '内江市', '乐山市', '南充市', '眉山市', '宜宾市', '广安市', '达州市', '雅安市', '巴中市', '资阳市'],
		'贵州省': ['贵阳市', '六盘水市', '遵义市', '安顺市', '毕节市', '铜仁市', '黔西南布依族苗族自治州', '黔东南苗族侗族自治州', '黔南布依族苗族自治州'],
		'云南省': ['昆明市', '曲靖市', '玉溪市', '保山市', '昭通市', '丽江市', '普洱市', '临沧市', '楚雄彝族自治州', '红河哈尼族彝族自治州', '文山壮族苗族自治州', '大理白族自治州'],
		'西藏自治区': ['拉萨市', '日喀则市', '昌都市', '林芝市', '山南市', '那曲市', '阿里地区'],
		'陕西省': ['西安市', '铜川市', '宝鸡市', '咸阳市', '渭南市', '延安市', '汉中市', '榆林市', '安康市', '商洛市'],
		'甘肃省': ['兰州市', '嘉峪关市', '金昌市', '白银市', '天水市', '武威市', '张掖市', '平凉市', '酒泉市', '庆阳市', '定西市', '陇南市'],
		'青海省': ['西宁市', '海东市', '海北藏族自治州', '黄南藏族自治州', '海南藏族自治州', '果洛藏族自治州', '玉树藏族自治州', '海西蒙古族藏族自治州'],
		'宁夏回族自治区': ['银川市', '石嘴山市', '吴忠市', '固原市', '中卫市'],
		'新疆维吾尔自治区': ['乌鲁木齐市', '克拉玛依市', '吐鲁番市', '哈密市', '昌吉回族自治州', '博尔塔拉蒙古自治州', '巴音郭楞蒙古自治州', '阿克苏地区', '喀什地区', '和田地区', '伊犁哈萨克自治州'],
		'香港特别行政区': ['香港岛', '九龙', '新界'],
		'澳门特别行政区': ['澳门半岛', '氹仔', '路环'],
		'台湾省': ['台北市', '新北市', '桃园市', '台中市', '台南市', '高雄市']
	};
	const provinceOptions = Object.keys(cityMap);
	const schoolStageOptions = ['小学', '初中', '高中', '本科', '硕士'];
	const hourOptions = Array.from({ length: 25 }, (_, index) => index);
	const minuteOptions = Array.from({ length: 12 }, (_, index) => index * 5);
	const gradeMap = {
		'小学': ['一年级', '二年级', '三年级', '四年级', '五年级', '六年级'],
		'初中': ['初一', '初二', '初三'],
		'高中': ['高一', '高二', '高三'],
		'本科': ['本科一年级', '本科二年级', '本科三年级', '本科四年级', '本科五年级'],
		'硕士': ['硕士一年级', '硕士二年级', '硕士三年级', '硕士四年级']
	};

	const form = reactive(buildPersonalProfile());
	const snapshot = ref({});
	const isEditing = ref(false);
	const avatarUploading = ref(false);
	const avatarVersion = ref(getAvatarVersion());

	const genderIndex = computed(() => Math.max(genderOptions.indexOf(form.gender), 0));
	const provinceIndex = computed(() => Math.max(provinceOptions.indexOf(form.province), 0));
	const cityOptions = computed(() => cityMap[form.province] || []);
	const cityIndex = computed(() => Math.max(cityOptions.value.indexOf(form.city), 0));
	const schoolStageIndex = computed(() => Math.max(schoolStageOptions.indexOf(form.schoolStage), 0));
	const gradeOptions = computed(() => gradeMap[form.schoolStage] || []);
	const gradeIndex = computed(() => Math.max(gradeOptions.value.indexOf(form.grade), 0));
	const hourIndex = computed(() => {
		const hour = Number(form.availableStudyHours || 0);
		return Math.max(hourOptions.indexOf(hour), 0);
	});
	const minuteIndex = computed(() => {
		const minute = Number(form.availableStudyMinutes || 0);
		return Math.max(minuteOptions.indexOf(minute), 0);
	});
	const requiresMajor = computed(() => ['本科', '硕士'].includes(form.schoolStage));
	const avatarDisplayUrl = computed(() => {
		const value = String(form.avatar || '').trim();
		if (!value) return '';
		const baseUrl = /^(https?:)?\/\//i.test(value)
			? value
			: `${BASE_URL.replace(/\/$/, '')}${value.startsWith('/') ? value : `/${value}`}`;
		return avatarVersion.value ? `${baseUrl}${baseUrl.includes('?') ? '&' : '?'}v=${avatarVersion.value}` : baseUrl;
	});

	const schoolDisplay = computed(() => {
		if (!form.schoolStage && !form.schoolName) {
			return '未填写学校';
		}
		if (!form.schoolName) {
			return form.schoolStage;
		}
		return `${form.schoolStage || '未填写学段'}-${form.schoolName}`;
	});

	const locationDisplay = computed(() => {
		if (!form.province && !form.city) {
			return '未填写';
		}
		return [form.province, form.city].filter(Boolean).join(' ');
	});

	const computedAge = computed(() => {
		if (!form.birthDate) {
			return null;
		}

		const birthDate = new Date(form.birthDate);
		if (Number.isNaN(birthDate.getTime())) {
			return null;
		}

		const today = new Date();
		let age = today.getFullYear() - birthDate.getFullYear();
		const monthDiff = today.getMonth() - birthDate.getMonth();
		if (monthDiff < 0 || (monthDiff === 0 && today.getDate() < birthDate.getDate())) {
			age -= 1;
		}
		return age >= 0 ? age : null;
	});

	const ageText = computed(() => {
		return computedAge.value === null ? '未填写' : `${computedAge.value} 岁`;
	});

	const availableStudyTimeText = computed(() => {
		const hours = Number(form.availableStudyHours || 0);
		const minutes = Number(form.availableStudyMinutes || 0);
		if (hours <= 0 && minutes <= 0) {
			return '未填写';
		}
		if (hours <= 0) {
			return `${minutes}分钟`;
		}
		if (minutes <= 0) {
			return `${hours}小时`;
		}
		return `${hours}小时${minutes}分钟`;
	});

	const selectedHourText = computed(() => `${Number(form.availableStudyHours || 0)} 小时`);

	const selectedMinuteText = computed(() => `${Number(form.availableStudyMinutes || 0)} 分钟`);

	const profileMetaText = computed(() => {
		const parts = [schoolDisplay.value, form.grade || '未填写年级'];
		if (requiresMajor.value) {
			parts.push(form.major || '未填写专业');
		}
		return parts.join(' · ');
	});

	const applyProfile = (profile) => {
		Object.keys(profile).forEach(key => {
			form[key] = profile[key];
		});
		form.learningPreference = Array.isArray(form.learningPreference)
			? form.learningPreference
			: [];
	};

	const loadProfile = async () => {
		try {
			const res = await getUserProfileApi();
			applyProfile(buildPersonalProfile(res.data || {}));
		} catch (error) {
			applyProfile(buildPersonalProfile());
		}
	};

	const goToLogin = () => {
		uni.reLaunch({
			url: '/pages/login/login'
		});
	};

	const goBack = () => {
		uni.navigateBack();
	};

	const startEdit = () => {
		snapshot.value = JSON.parse(JSON.stringify(form));
		form.learningPreference = (form.learningPreference || [])
			.filter(item => preferenceOptions.includes(item));
		isEditing.value = true;
	};

	const cancelEdit = () => {
		applyProfile(snapshot.value);
		isEditing.value = false;
	};

	const handleBirthDateChange = (event) => {
		form.birthDate = event.detail.value;
	};

	const handleGenderChange = (event) => {
		form.gender = genderOptions[event.detail.value];
	};

	const handleProvinceChange = (event) => {
		form.province = provinceOptions[event.detail.value];
		form.city = (cityMap[form.province] || [])[0] || '';
	};

	const handleCityChange = (event) => {
		form.city = cityOptions.value[event.detail.value];
	};

	const handleSchoolStageChange = (event) => {
		form.schoolStage = schoolStageOptions[event.detail.value];
		form.grade = (gradeMap[form.schoolStage] || [])[0] || '';
		if (!requiresMajor.value) {
			form.major = '';
		}
	};

	const handleGradeChange = (event) => {
		form.grade = gradeOptions.value[event.detail.value];
	};

	const handleHourChange = (event) => {
		form.availableStudyHours = hourOptions[event.detail.value];
	};

	const handleMinuteChange = (event) => {
		form.availableStudyMinutes = minuteOptions[event.detail.value];
	};

	const togglePreference = (preference) => {
		const preferences = form.learningPreference || [];
		const index = preferences.indexOf(preference);
		if (index >= 0) {
			preferences.splice(index, 1);
			return;
		}
		if (preferences.length >= 6) {
			uni.showToast({
				title: '最多选择 6 个学习偏好',
				icon: 'none'
			});
			return;
		}
		preferences.push(preference);
	};

	const selectAvatar = () => {
		if (avatarUploading.value) return;
		uni.chooseImage({
			count: 1,
			sizeType: ['compressed'],
			sourceType: ['album', 'camera'],
			success: async (result) => {
				const file = result.tempFiles?.[0];
				const filePath = result.tempFilePaths?.[0];
				if (!filePath) return;
				if (Number(file?.size || 0) > 8 * 1024 * 1024) {
					uni.showToast({ title: '头像图片不能超过 8MB', icon: 'none' });
					return;
				}
				avatarUploading.value = true;
				uni.showLoading({ title: '上传头像中...' });
				try {
					const response = await uploadUserAvatarApi(filePath);
					applyProfile(buildPersonalProfile(response.data || {}));
					if (isEditing.value) snapshot.value.avatar = form.avatar;
					avatarVersion.value = markAvatarUpdated();
					uni.setStorageSync('personalProfile', JSON.parse(JSON.stringify(form)));
					uni.hideLoading();
					uni.showToast({ title: '头像已更新', icon: 'success' });
				} catch (error) {
					uni.hideLoading();
					uni.showToast({ title: error?.message || '头像上传失败', icon: 'none' });
				} finally {
					avatarUploading.value = false;
				}
			}
		});
	};

	const handleAvatarClick = () => {
		if (isEditing.value) {
			selectAvatar();
			return;
		}
		const previewUrl = avatarDisplayUrl.value;
		if (!previewUrl) {
			uni.showToast({ title: '暂无头像可查看', icon: 'none' });
			return;
		}
		uni.previewImage({
			current: previewUrl,
			urls: [previewUrl]
		});
	};

	const saveProfile = async () => {
		form.school = schoolDisplay.value === '未填写学校' ? '' : schoolDisplay.value;
		form.city = form.city || '';
		form.availableStudyTime = availableStudyTimeText.value === '未填写' ? '' : availableStudyTimeText.value;
		const payload = {
			nickname: form.nickname,
			avatar: form.avatar,
			birthDate: form.birthDate,
			gender: form.gender,
			province: form.province,
			city: form.city,
			schoolStage: form.schoolStage,
			schoolName: form.schoolName,
			grade: form.grade,
			major: requiresMajor.value ? form.major : '',
			availableStudyHours: Number(form.availableStudyHours || 0),
			availableStudyMinutes: Number(form.availableStudyMinutes || 0),
			learningPreference: form.learningPreference
		};

		uni.showLoading({
			title: '保存中...'
		});

		try {
			const res = await updateUserProfileApi(payload);
			applyProfile(buildPersonalProfile(res.data || payload));
			uni.setStorageSync('personalProfile', JSON.parse(JSON.stringify(form)));
			isEditing.value = false;
			uni.showToast({
				title: '已保存',
				icon: 'success'
			});
		} catch (error) {
			uni.showToast({
				title: error?.message || '保存失败',
				icon: 'none'
			});
		} finally {
			uni.hideLoading();
		}
	};

	onShow(() => {
		if (!uni.getStorageSync('token')) {
			goToLogin();
			return;
		}

		avatarVersion.value = getAvatarVersion();
		loadProfile();
	});
</script>

<style lang="scss" scoped>
	.page-container {
		position: relative;
		isolation: isolate;
		min-height: 100vh;
		box-sizing: border-box;
		background: transparent;
		padding: 0 40rpx 110rpx;
	}

	.custom-nav {
		position: relative;
		z-index: 20;
		display: flex;
		align-items: center;
		justify-content: space-between;
		height: 88rpx;
		box-sizing: content-box;
		margin: 0 -12rpx 22rpx;
		padding-top: calc(var(--status-bar-height) + 8rpx);
		background: transparent;
	}

	.nav-side {
		width: 68rpx;
		height: 68rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.nav-back {
		background: rgba(255, 255, 255, 0.54);
		border: 1rpx solid rgba(57, 82, 105, 0.07);
		box-shadow: 0 8rpx 22rpx rgba(36, 55, 73, 0.05);
		transition: transform 0.18s ease, background 0.18s ease;
	}

	.nav-back:active,
	.nav-back--pressed {
		transform: scale(0.92);
		background: rgba(255, 255, 255, 0.7);
	}

	.nav-title {
		color: #1a1a1a;
		font-size: 32rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
	}

	.glass-card {
		background: rgba(255, 255, 255, 0.94);
		border: 2rpx solid rgba(57, 82, 105, 0.065);
		border-radius: 28rpx;
		box-shadow: 0 18rpx 46rpx rgba(27, 47, 66, 0.065);
	}

	.profile-card {
		position: relative;
		overflow: hidden;
		padding: 38rpx 36rpx 34rpx;
		display: flex;
		flex-direction: column;
		align-items: center;
		margin-bottom: 26rpx;
		background: linear-gradient(150deg, #ffffff 0%, #f9fcfd 55%, #edf7f6 100%);
		text-align: center;
	}

	.profile-glow {
		position: absolute;
		top: -150rpx;
		right: -85rpx;
		width: 360rpx;
		height: 360rpx;
		border-radius: 50%;
		background: radial-gradient(circle, rgba(67, 157, 147, 0.16) 0%, rgba(78, 129, 201, 0.06) 48%, rgba(78, 129, 201, 0) 72%);
		pointer-events: none;
	}

	.avatar-wrap {
		position: relative;
		z-index: 1;
		width: 138rpx;
		height: 138rpx;
		background-color: $a3-bg-input;
		border-radius: 50%;
		display: flex;
		align-items: center;
		justify-content: center;
		margin-bottom: 20rpx;
		border: 6rpx solid rgba(255, 255, 255, 0.92);
		box-shadow: 0 13rpx 30rpx rgba(37, 72, 94, 0.13);
	}

	.avatar-wrap.uploading { opacity: .72; }
	.avatar-wrap.editable { box-shadow: 0 13rpx 30rpx rgba(37, 72, 94, 0.13), 0 0 0 7rpx rgba(67, 159, 150, 0.08); }

	.avatar-image { width: 100%; height: 100%; border-radius: 50%; }

	.avatar-edit-badge {
		position: absolute;
		right: -2rpx;
		bottom: 2rpx;
		width: 44rpx;
		height: 44rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		border: 4rpx solid #ffffff;
		border-radius: 50%;
		background: linear-gradient(135deg, #3ca99d, #438fd0);
		box-shadow: 0 6rpx 14rpx rgba(48,130,148,.22);
	}

	.avatar-edit-badge.preview {
		background: linear-gradient(135deg, #7389a9, #5577a9);
		box-shadow: 0 6rpx 14rpx rgba(69, 91, 126, 0.2);
	}

	.avatar-hint {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		gap: 8rpx;
		margin-top: 14rpx;
		padding: 8rpx 14rpx;
		border-radius: 999rpx;
		background: rgba(242, 245, 248, 0.86);
		font-size: 20rpx;
		color: #7f8d9c;
	}

	.nickname {
		position: relative;
		z-index: 1;
		font-size: 40rpx;
		font-weight: 700;
		color: #1a1a1a;
		margin-bottom: 8rpx;
	}

	.profile-meta {
		position: relative;
		z-index: 1;
		max-width: 560rpx;
		font-size: 22rpx;
		color: #788796;
		line-height: 1.5;
	}

	.edit-profile-button {
		position: relative;
		z-index: 1;
		width: 100%;
		max-width: 520rpx;
		height: 78rpx;
		box-sizing: border-box;
		margin-top: 28rpx;
		border: 2rpx solid rgba(255, 255, 255, 0.5);
		border-radius: 20rpx;
		background: linear-gradient(135deg, #4da89a 0%, #4e84c6 100%);
		box-shadow: 0 12rpx 26rpx rgba(60, 125, 143, 0.22);
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 10rpx;
		color: #ffffff;
		font-size: 24rpx;
		font-weight: 700;
		transition: transform 0.16s, box-shadow 0.16s;
	}

	.edit-profile-button:active,
	.edit-profile-button--pressed {
		transform: scale(0.98);
		box-shadow: 0 7rpx 18rpx rgba(60, 125, 143, 0.18);
	}

	.editing-badge {
		position: relative;
		z-index: 1;
		display: flex;
		align-items: center;
		gap: 10rpx;
		margin-top: 24rpx;
		padding: 10rpx 18rpx;
		border-radius: 999rpx;
		background: #eaf7f2;
		color: #3d8f70;
		font-size: 20rpx;
		font-weight: 700;
	}

	.editing-dot {
		width: 9rpx;
		height: 9rpx;
		border-radius: 50%;
		background: #43a67c;
		box-shadow: 0 0 0 5rpx rgba(67, 166, 124, 0.1);
	}

	.form-card {
		padding: 22rpx 30rpx 14rpx;
	}

	.study-card {
		margin-top: 24rpx;
	}

	.info-card-heading {
		display: flex;
		align-items: center;
		gap: 13rpx;
		padding: 2rpx 0 18rpx;
		border-bottom: 2rpx solid rgba(59, 83, 106, 0.07);
	}

	.info-card-icon {
		width: 52rpx;
		height: 52rpx;
		border-radius: 16rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		flex-shrink: 0;
	}

	.info-card-icon.basic {
		background: #eaf0ff;
	}

	.info-card-icon.study {
		background: #e8f6f1;
	}

	.info-card-title {
		color: #273441;
		font-size: 28rpx;
		font-weight: 700;
	}

	.field-row {
		min-height: 90rpx;
		display: flex;
		align-items: center;
		justify-content: space-between;
		border-bottom: 2rpx solid rgba(59, 83, 106, 0.07);

		&:last-of-type {
			border-bottom: none;
		}
	}

	.field-label {
		font-size: 26rpx;
		font-weight: 700;
		color: #293642;
		flex-shrink: 0;
		margin-right: 24rpx;
	}

	.field-value {
		font-size: 26rpx;
		font-weight: 600;
		color: #6f7e8d;
		text-align: right;
		flex: 1;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.field-input,
	.picker-value {
		flex: 1;
		min-width: 340rpx;
		height: 68rpx;
		font-size: 24rpx;
		color: #1a1a1a;
		text-align: right;
		background-color: #f5f7fa;
		border: 2rpx solid #edf0f4;
		border-radius: 16rpx;
		padding: 0 20rpx;
		box-sizing: border-box;
		line-height: 68rpx;
	}

	.field-row > picker {
		flex: 1;
		min-width: 0;
	}

	.multi-picker {
		flex: 1;
		display: flex;
		justify-content: flex-end;
		gap: 14rpx;
		flex-wrap: nowrap;
		min-width: 0;
	}

	.school-editor {
		flex: 1;
		display: flex;
		justify-content: flex-end;
		align-items: center;
		gap: 14rpx;
		min-width: 0;
	}

	.time-editor {
		flex: 1;
		display: flex;
		justify-content: flex-end;
		align-items: center;
		gap: 14rpx;
		min-width: 0;
	}

	.picker-chip {
		width: 165rpx;
		height: 68rpx;
		line-height: 68rpx;
		background-color: #f5f7fa;
		border: 2rpx solid #edf0f4;
		border-radius: 16rpx;
		padding: 0 16rpx;
		box-sizing: border-box;
		font-size: 22rpx;
		color: #1a1a1a;
		text-align: center;
		white-space: nowrap;
		overflow: hidden;
		text-overflow: ellipsis;
	}

	.time-picker {
		width: 146rpx;
		height: 68rpx;
		line-height: 68rpx;
		background-color: #f5f7fa;
		border: 2rpx solid #edf0f4;
		border-radius: 16rpx;
		padding: 0 16rpx;
		box-sizing: border-box;
		font-size: 22rpx;
		color: #1a1a1a;
		text-align: center;
	}

	.school-input {
		flex: 1;
		min-width: 0;
		height: 68rpx;
		font-size: 22rpx;
		color: #1a1a1a;
		text-align: right;
		background-color: #f5f7fa;
		border: 2rpx solid #edf0f4;
		border-radius: 16rpx;
		padding: 0 20rpx;
		box-sizing: border-box;
	}

	.preference-block {
		margin-top: 0;
		padding: 26rpx 0 12rpx;
	}

	.preference-options {
		display: flex;
		flex-wrap: wrap;
		gap: 14rpx;
		margin-top: 18rpx;
	}

	.preference-option {
		font-size: 22rpx;
		font-weight: 700;
		color: #72808e;
		background-color: #f3f5f8;
		border: 2rpx solid #edf0f4;
		border-radius: 20rpx;
		padding: 11rpx 18rpx;

		&.selected {
			color: #ffffff;
			background: linear-gradient(135deg, #55aa9d, #5684c9);
			border-color: transparent;
			box-shadow: 0 7rpx 16rpx rgba(72, 132, 154, 0.16);
		}
	}

	.tag-row {
		display: flex;
		flex-wrap: wrap;
		gap: 14rpx;
		margin-top: 18rpx;
	}

	.tag {
		font-size: 22rpx;
		font-weight: 700;
		color: #5476a8;
		background-color: #ebf1fb;
		border: 2rpx solid rgba(84, 118, 168, 0.06);
		border-radius: 999rpx;
		padding: 9rpx 16rpx;
	}

	.tag:nth-child(3n + 2) {
		color: #7663a5;
		background-color: #f1edfa;
		border-color: rgba(118, 99, 165, 0.06);
	}

	.tag:nth-child(3n) {
		color: #4b8a72;
		background-color: #eaf6f1;
		border-color: rgba(75, 138, 114, 0.06);
	}

	.edit-actions {
		position: sticky;
		z-index: 10;
		bottom: calc(18rpx + env(safe-area-inset-bottom));
		display: flex;
		gap: 16rpx;
		margin-top: 26rpx;
		padding: 12rpx;
		border: 1rpx solid rgba(56, 82, 104, 0.08);
		border-radius: 28rpx;
		background: rgba(255, 255, 255, 0.78);
		box-shadow: 0 18rpx 46rpx rgba(28, 50, 69, 0.11);
		backdrop-filter: blur(22rpx) saturate(1.15);
		-webkit-backdrop-filter: blur(22rpx) saturate(1.15);
	}

	.action-button {
		flex: 1;
		height: 86rpx;
		border-radius: 20rpx;
		display: flex;
		align-items: center;
		justify-content: center;
		gap: 10rpx;
		box-sizing: border-box;
		font-size: 30rpx;
		font-weight: 700;
		letter-spacing: 1rpx;
		transition: transform 0.18s ease, opacity 0.18s ease, box-shadow 0.18s ease;
	}

	.cancel-action {
		color: #687786;
		border: 1rpx solid rgba(91, 112, 132, 0.09);
		background: linear-gradient(145deg, rgba(246, 248, 250, 0.96), rgba(234, 240, 244, 0.92));
	}

	.save-action {
		color: #ffffff;
		border: 1rpx solid rgba(255, 255, 255, 0.34);
		background: linear-gradient(135deg, #45b4a7 0%, #438fc8 100%);
		box-shadow: 0 10rpx 24rpx rgba(54, 137, 154, 0.24);
	}

	.action-button:active,
	.action-button--pressed {
		transform: scale(0.97);
		opacity: 0.9;
	}

/* 电脑与平板：内容列居中 */
.custom-nav { @include a3-desktop-block($a3-reading-max); }
.profile-card, .form-card, .edit-actions { @include a3-desktop($a3-reading-max); }
</style>
