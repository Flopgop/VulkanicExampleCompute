struct PushData {
    float num;
}

[vk::binding(0, 0)]
RWStructuredBuffer<float> outputData;

[shader("compute")]
[numthreads(1,1,1)]
void main(
    uniform PushData push
) {
    outputData[0] = push.num * push.num;
}