#import "Payment-Bridging-Header.h"
#import <AlipaySDK/AlipaySDK.h>
#import <UPPaymentControlMini/UPPaymentControl.h>

static CompletionBlock alipayResult(CXTResult completion) {
    return ^(NSDictionary *result) {
        id status = result[@"resultStatus"];
        completion([status isKindOfClass:NSString.class] ? status : nil);
    };
}

void CXTPayAlipay(NSString *order, NSString *scheme, CXTResult completion) {
    [[AlipaySDK defaultService] payOrder:order fromScheme:scheme callback:alipayResult(completion)];
}

void CXTHandleAlipay(NSURL *url, CXTResult completion) {
    [[AlipaySDK defaultService] processOrderWithPaymentResult:url standbyCallback:alipayResult(completion)];
}

BOOL CXTPayUnion(NSString *tn, NSString *scheme, UIViewController *controller) {
    return [[UPPaymentControl defaultControl] startPay:tn fromScheme:scheme mode:@"00" viewController:controller];
}

void CXTHandleUnion(NSURL *url, CXTResult completion) {
    [[UPPaymentControl defaultControl] handlePaymentResult:url completeBlock:^(NSString *code, NSDictionary *data) {
        completion(code);
    }];
}
